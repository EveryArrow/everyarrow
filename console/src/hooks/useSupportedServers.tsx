import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { unwrapArrayResponse } from '../utils/resourcePayload';

const useSupportedServers = () => {
  return useSWR<SupportedServer[]>(
    ['get_supported_servers_with_properties', {}],
    ([type]) =>
      sendQuery(null, { type }).then((res: unknown) =>
        unwrapArrayResponse<SupportedServer>(res, [
          'supported_servers',
          'servers',
        ])
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      revalidateIfStale: false,
      dedupingInterval: 300_000,
      keepPreviousData: true,
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useSupportedServers;
