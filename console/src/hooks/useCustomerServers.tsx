import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import CustomerServer from '../models/everyarrow/CustomerServer';
import useSWR from 'swr';
import { unwrapArrayResponse } from '../utils/resourcePayload';

const useCustomerServers = () => {
  return useSWR<CustomerServer[]>(
    ['get_customer_servers', {}],
    ([type]) =>
      sendQuery(null, { type }).then((res: unknown) =>
        unwrapArrayResponse<CustomerServer>(res, [
          'customer_servers',
          'servers',
        ])
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      dedupingInterval: 30_000,
      keepPreviousData: true,
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useCustomerServers;
