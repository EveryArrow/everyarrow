import { useEffect, useMemo, useRef, useState } from 'react';
import useSWR from 'swr';
import {
  dittoeDiscoveryCacheKey,
  type DittoeConnectionRole,
} from '../dittoe/discoveryContract';
import {
  readResourceDiscovery,
  startResourceDiscovery,
  type DiscoveryProgress,
} from '../dittoe/discoveryProgress';
import { useUserStore } from '../store/userStore';

/** SWR owns request/status lifetimes; changing context cannot publish an old catalog. */
export function useResourceDiscoveryProgress(
  projectId: string | null | undefined,
  customerServerId: number | null | undefined,
  role: DittoeConnectionRole,
  enabled: boolean
) {
  const principal = useUserStore((state) => state.userInfo.principal_id);
  const catalogKey = enabled
    ? dittoeDiscoveryCacheKey(projectId, customerServerId, role)
    : null;
  const context = catalogKey
    ? [...catalogKey, principal ?? 'unresolved-principal']
    : null;
  const identity = JSON.stringify(context);
  const clock = useRef<{
    identity: string;
    startedAt: number;
    session: string;
  } | null>(null);
  if (clock.current?.identity !== identity) {
    clock.current = {
      identity,
      startedAt: Date.now(),
      session: crypto.randomUUID(),
    };
  }
  // Reopening the wizard refreshes the catalog; rerenders never start another operation.
  const key = context ? [...context, 'operation', clock.current.session] : null;
  const [now, setNow] = useState(Date.now);
  const operation = useSWR(
    key,
    () => startResourceDiscovery(projectId!, customerServerId!, role),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      revalidateIfStale: false,
      shouldRetryOnError: false,
    }
  );
  const requestId = operation.data?.requestId;
  const status = useSWR(
    requestId ? ['discovery-status', principal, identity, requestId] : null,
    () => readResourceDiscovery(requestId!, customerServerId!, role),
    {
      refreshInterval: (value) => (value?.completed ? 0 : 1000),
      dedupingInterval: 500,
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      revalidateIfStale: false,
      shouldRetryOnError: false,
    }
  );
  const error = operation.error || status.error;
  const isLoading = !!key && !error && !status.data?.completed;
  useEffect(() => {
    if (!isLoading) return;
    setNow(Date.now());
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [identity, isLoading]);
  const message =
    status.data?.message ??
    (requestId
      ? 'Waiting for catalog discovery'
      : 'Requesting resource catalog');
  const discoveredCount = status.data?.discoveredCount ?? 0;
  const elapsedSeconds = Math.max(
    0,
    Math.floor(
      (now - (operation.data?.startedAt ?? clock.current.startedAt)) / 1000
    )
  );
  const progress = useMemo<DiscoveryProgress>(
    () => ({ message, discoveredCount, elapsedSeconds }),
    [message, discoveredCount, elapsedSeconds]
  );
  return {
    data: status.data?.discovery,
    error,
    isLoading,
    isValidating: isLoading,
    progress,
  };
}
