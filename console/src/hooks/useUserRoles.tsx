import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import useSWR from 'swr';
import { useUserStore } from '../store/userStore';
import { useConsoleStore } from '../store/consoleStore';

export interface PrincipalRoleAssignment {
  assignment_id: string;
  principal_id: string;
  role_id: string;
  is_active_row?: boolean;
  scope_kind?: string | null;
  customer_id?: string | null;
  console_id?: string | null;
  project_id?: string | null;
}

const useUserRoles = (principalId?: string) => {
  const actor = useUserStore((state) => state.userInfo.principal_id);
  const consoleId = useConsoleStore((state) => state.consoleId);
  return useSWR<PrincipalRoleAssignment[]>(
    principalId
      ? ['get_principal_role_assignments', principalId, actor, consoleId]
      : null,
    ([type]) =>
      sendQuery(null, {
        type,
        params: { principal_id: principalId, project_id: null },
      }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useUserRoles;
