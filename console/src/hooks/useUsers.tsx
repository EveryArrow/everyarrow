import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import useSWR from 'swr';
import User from '../models/User';
import { useUserStore } from '../store/userStore';
import { useConsoleStore } from '../store/consoleStore';

const useUsers = () => {
  const actor = useUserStore((state) => state.userInfo.principal_id);
  const consoleId = useConsoleStore((state) => state.consoleId);
  const params = { project_id: null };
  return useSWR<User[]>(
    ['get_principals', params, actor, consoleId],
    ([type, requestParams]) => sendQuery(null, { type, params: requestParams }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useUsers;
