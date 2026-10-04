import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import useSWR from 'swr';
import { Resource } from '../models/everyarrow/Resource';
import { Server } from '../models/everyarrow/Server';
import { unwrapResourceList } from '../utils/resourcePayload';

const useServerResources = (server: Server | null, customerServerId?: number | null) => {
  return useSWR<Resource[]>(
    server ? ['get_server_resources', customerServerId ? { customer_server_id: customerServerId } : { server }] : null,
    ([type, params]) =>
      sendQuery(null, { type, params }, 600000).then((res: unknown) =>
        unwrapResourceList(res)
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useServerResources;
