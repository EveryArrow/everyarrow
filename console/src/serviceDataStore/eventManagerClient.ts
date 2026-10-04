import type {
  ServiceBinding,
  ServiceDataRow,
  ServiceDataStoreClient,
} from './types';

export const eventManagerDataStoreClient: ServiceDataStoreClient = {
  execute: async (
    binding: ServiceBinding,
    params: ServiceDataRow,
    controller?: AbortController
  ) => {
    const { sendEvent, sendQuery } = await import('../hooks/useBackend');
    const payload = {
      type: binding.type,
      params,
    };

    if (binding.channel === 'event') {
      return sendEvent(controller ?? null, payload);
    }

    return sendQuery(controller ?? null, payload);
  },
};
