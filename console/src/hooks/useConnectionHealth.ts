import { useEffect, useMemo, useState } from 'react';
import CustomerServer from '../models/everyarrow/CustomerServer';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { sendEvent } from './useBackend';
import { buildServer } from '../utils';
import { isMatrixSupportedServer } from '../utils/connectorSupport';

export type ConnectionHealth = 'working' | 'failing' | 'checking' | 'unknown';

const HEALTH_CACHE_TTL_MS = 60_000;
const healthCache = new Map<
  number,
  { health: Exclude<ConnectionHealth, 'checking'>; checkedAt: number }
>();
const healthChecksInFlight = new Map<
  number,
  Promise<Exclude<ConnectionHealth, 'checking' | 'unknown'>>
>();

let healthIdentityRevision = 0;
export const resetConnectionHealth = () => {
  healthIdentityRevision++;
  healthCache.clear();
  healthChecksInFlight.clear();
};

const getCachedHealth = (serverId: number) => {
  const cached = healthCache.get(serverId);
  if (!cached || Date.now() - cached.checkedAt >= HEALTH_CACHE_TTL_MS) {
    healthCache.delete(serverId);
    return null;
  }

  return cached.health;
};

export const useConnectionHealth = (
  customerServers: CustomerServer[] | undefined,
  supportedServers: SupportedServer[] | undefined
) => {
  const [connectionHealthById, setConnectionHealthById] = useState<
    Record<number, ConnectionHealth>
  >({});

  useEffect(() => {
    if (!customerServers?.length || !supportedServers?.length) {
      return;
    }

    let cancelled = false;

    const runChecks = async () => {
      setConnectionHealthById((prev) => {
        const next = { ...prev };
        customerServers.forEach((server) => {
          next[server.id] =
            getCachedHealth(server.id) ??
            (isMatrixSupportedServer(server) ? 'checking' : 'unknown');
        });
        return next;
      });

      const checkConnection = async (customerServer: CustomerServer) => {
        const cached = getCachedHealth(customerServer.id);
        if (cached) {
          return cached;
        }

        const supportedServer =
          supportedServers.find(
            (server) => server.id === customerServer.supported_server_id
          ) ?? null;

        if (!supportedServer || !isMatrixSupportedServer(customerServer)) {
          return 'unknown' as const;
        }

        const server = buildServer(supportedServer, customerServer.name, {
          ...customerServer.connection_details,
        });
        server.id = customerServer.id;
        server.additionalProperties =
          customerServer.additional_properties ?? {};

        let check = healthChecksInFlight.get(customerServer.id);
        if (!check) {
          const revision = healthIdentityRevision;
          check = sendEvent(
            null,
            { type: 'test_connection', params: { server } },
            30000
          )
            .then(() => 'working' as const)
            .catch(() => 'failing' as const)
            .then((health) => {
              if (revision === healthIdentityRevision)
                healthCache.set(customerServer.id, {
                  health,
                  checkedAt: Date.now(),
                });
              return health;
            })
            .finally(() => {
              if (revision === healthIdentityRevision)
                healthChecksInFlight.delete(customerServer.id);
            });
          healthChecksInFlight.set(customerServer.id, check);
        }

        return check;
      };

      const queue = customerServers.filter(isMatrixSupportedServer);
      const concurrency = Math.min(2, queue.length);

      await Promise.all(
        Array.from({ length: concurrency }, async () => {
          while (queue.length && !cancelled) {
            const next = queue.shift();
            if (next) {
              const health = await checkConnection(next);
              if (!cancelled) {
                setConnectionHealthById((previous) => ({
                  ...previous,
                  [next.id]: health,
                }));
              }
            }
          }
        })
      );
    };

    const timer = window.setTimeout(runChecks, 250);

    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [customerServers, supportedServers]);

  const sortCustomerServers = useMemo(
    () => (servers: CustomerServer[]) => {
      return [...servers].sort((a, b) => a.name.localeCompare(b.name));
    },
    []
  );

  return {
    connectionHealthById,
    sortCustomerServers,
  };
};
