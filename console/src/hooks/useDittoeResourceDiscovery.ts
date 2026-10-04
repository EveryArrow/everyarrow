import useSWR, { unstable_serialize, useSWRConfig } from 'swr';
import { useRef } from 'react';
import { useResourceDiscoveryProgress } from './useResourceDiscoveryProgress';
import { useUserStore } from '../store/userStore';
import { reusableFieldResult } from '../dittoe/fieldDiscoveryCache';
import { sendQuery } from './useBackend';
import {
  DITTOE_DISCOVERY_CONTRACT_VERSION,
  assertDittoeDiscoveryContext,
  assertDittoeFieldsContext,
  dittoeDiscoveryCacheKey,
  dittoeFieldsCacheKey,
  parseDittoeResourceDiscovery,
  parseDittoeResourceFields,
  type DittoeConnectionRole,
  type DittoeResourceReference,
} from '../dittoe/discoveryContract';

export const useDittoeResourceDiscovery = (
  projectId: string | null | undefined,
  customerServerId: number | null | undefined,
  role: DittoeConnectionRole,
  withProgress = false
) => {
  const tracked = useResourceDiscoveryProgress(projectId, customerServerId, role, withProgress);
  const discovery = useSWR(
    withProgress ? null : dittoeDiscoveryCacheKey(projectId, customerServerId, role),
    () =>
      sendQuery(null, {
        type: 'get_dittoe_resource_discovery',
        params: {
          contract_version: DITTOE_DISCOVERY_CONTRACT_VERSION,
          project_id: projectId,
          customer_server_id: customerServerId,
          role,
        },
      })
        .then(parseDittoeResourceDiscovery)
        .then((discovery) =>
          assertDittoeDiscoveryContext(
            discovery,
            customerServerId as number,
            role
          )
        ),
    { revalidateOnFocus: false, revalidateOnReconnect: false }
  );
  return withProgress ? tracked : { ...discovery, progress: undefined };
};

export const loadDittoeResourceFields = (
  projectId: string,
  role: DittoeConnectionRole,
  reference: DittoeResourceReference,
  controller: AbortController | null = null
) =>
  sendQuery(controller, {
    type: 'get_dittoe_resource_fields',
    params: {
      contract_version: DITTOE_DISCOVERY_CONTRACT_VERSION,
      project_id: projectId,
      role,
      resource_reference: reference,
    },
  })
    .then(parseDittoeResourceFields)
    .then((fields) => ({
      ...assertDittoeFieldsContext(fields, reference),
      discoveredAt: Date.now(),
    }));

function scopedFieldsKey(
  projectId: string | null | undefined,
  role: DittoeConnectionRole,
  reference: DittoeResourceReference | null | undefined,
  principal: string | undefined
) {
  const key = dittoeFieldsCacheKey(projectId, role, reference);
  return key ? [...key, principal ?? 'unresolved-principal'] : null;
}

/** Reuse this wizard session's successful field results, never an authorization decision. */
export function useWizardFieldLoader(isOpen: boolean) {
  const { cache, mutate } = useSWRConfig();
  const session = useRef({ open: false, startedAt: Date.now() });
  if (session.current.open !== isOpen)
    session.current = { open: isOpen, startedAt: Date.now() };
  return async (
    projectId: string,
    role: DittoeConnectionRole,
    reference: DittoeResourceReference,
    controller: AbortController
  ) => {
    controller.signal.throwIfAborted();
    const startedAt = session.current.startedAt;
    const principal = useUserStore.getState().userInfo.principal_id;
    const key = scopedFieldsKey(projectId, role, reference, principal)!;
    const entry = cache.get(unstable_serialize(key));
    const reused =
      principal && !entry?.error && !entry?.isValidating
        ? reusableFieldResult(entry?.data, reference, session.current.startedAt)
        : undefined;
    if (reused) return reused;
    const result = await loadDittoeResourceFields(
      projectId,
      role,
      reference,
      controller
    );
    controller.signal.throwIfAborted();
    if (
      principal !== useUserStore.getState().userInfo.principal_id ||
      !session.current.open ||
      startedAt !== session.current.startedAt
    ) {
      throw new DOMException('Wizard session changed', 'AbortError');
    }
    if (
      principal &&
      principal === useUserStore.getState().userInfo.principal_id
    ) {
      await mutate(key, result, { revalidate: false });
    }
    return result;
  };
}

export const useDittoeResourceFields = (
  projectId: string | null | undefined,
  role: DittoeConnectionRole,
  reference: DittoeResourceReference | null | undefined
) => {
  const principal = useUserStore((state) => state.userInfo.principal_id);
  return useSWR(
    scopedFieldsKey(projectId, role, reference, principal),
    () =>
      loadDittoeResourceFields(
        projectId as string,
        role,
        reference as DittoeResourceReference
      ),
    { revalidateOnFocus: false, revalidateOnReconnect: false }
  );
};
