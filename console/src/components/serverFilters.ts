import type CustomerServer from '../models/everyarrow/CustomerServer';
import type { SupportedServer } from '../models/everyarrow/SupportedServer';
import { isMatrixSupportedServer } from '../utils/connectorSupport';

export const canSelectSavedConnection = (
  server: CustomerServer,
  useAuthorizedSavedConnectionDiscovery = false
) => useAuthorizedSavedConnectionDiscovery || isMatrixSupportedServer(server);

export const filterSupportedServersByPredicate = (
  supportedServers: SupportedServer[],
  supportedServerFilter?: (server: SupportedServer) => boolean
) =>
  supportedServerFilter
    ? supportedServers.filter(supportedServerFilter)
    : supportedServers;

export function filterCustomerServersBySupportedServer(
  customerServers: CustomerServer[],
  supportedServers: SupportedServer[],
  supportedServerFilter?: (server: SupportedServer) => boolean
) {
  if (!supportedServerFilter) {
    return customerServers;
  }

  const allowedServerIds = new Set(
    supportedServers.filter(supportedServerFilter).map((server) => server.id)
  );
  return customerServers.filter((server) =>
    allowedServerIds.has(server.supported_server_id)
  );
}
