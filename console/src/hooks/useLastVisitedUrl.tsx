import { sendQuery } from './useBackend';
import { unwrapResponse } from '../utils/unwrapResponse';
import { mayPersistPrincipalData } from '../services/impersonationTransport';

export default function useLastVisitedUrl() {
  const getLastVisitedUrl = async (): Promise<string | null> => {
    if (!mayPersistPrincipalData()) return null;
    const abortController = new AbortController();
    const response = await sendQuery(abortController, {
      type: 'get_last_visited_url',
    });
    const data = unwrapResponse(response) as {
      last_visited_url?: string | null;
    } | null;
    return data?.last_visited_url || null;
  };

  return {
    getLastVisitedUrl,
  };
}
