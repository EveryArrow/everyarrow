import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import useSWR from 'swr';
import ServerStrategy from '../models/everyarrow/ServerStrategy';
import { unwrapArrayResponse } from '../utils/resourcePayload';

const useServersStrategies = () => {
  return useSWR<ServerStrategy[]>(
    ['get_server_strategies', {}],
    ([type]) =>
      sendQuery(null, { type }).then((res: unknown) =>
        unwrapArrayResponse<ServerStrategy>(res, ['server_strategies', 'strategies'])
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

export default useServersStrategies;
