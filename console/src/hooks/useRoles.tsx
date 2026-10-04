import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import useSWR from 'swr';
import { Role } from '../models/everyarrow/Role';
import { useUserStore } from '../store/userStore';
import { useConsoleStore } from '../store/consoleStore';

const useRoles = () => {
  const actor = useUserStore((state) => state.userInfo.principal_id);
  const consoleId = useConsoleStore((state) => state.consoleId);
  return useSWR<Role[]>(
    ['get_roles', { project_id: null }, actor, consoleId],
    ([type]) => sendQuery(null, { type, params: { project_id: null } }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useRoles;
