import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import useSWR from 'swr';
import ApiKeyWithApplication from '../models/ApiKeyWithApplication';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function unwrap(res: any) {
  if (res?.body?.success === false) {
    throw new Error(res.body.message || 'Failed to load API keys');
  }

  if (Array.isArray(res?.body?.data)) {
    return res.body.data;
  }

  if (Array.isArray(res?.body)) {
    return res.body;
  }

  // Direct array response (no body wrapper)
  if (Array.isArray(res)) {
    return res;
  }

  return [];
}

const useApiKeysGetAllForUser = () => {
  return useSWR<ApiKeyWithApplication[]>(
    ['api_key_list_by_principal', {}],
    ([type]) =>
      sendQuery(null, { type, params: {} }).then((res) => unwrap(res)),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useApiKeysGetAllForUser;
