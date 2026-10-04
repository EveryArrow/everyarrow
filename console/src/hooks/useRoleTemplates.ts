import useSWR from 'swr';
import { toast } from 'sonner';
import { RoleTemplate } from '../models/everyarrow/Role';
import { getRoleTemplates } from '../services/roleManagement';

const useRoleTemplates = () =>
  useSWR<RoleTemplate[]>('get_role_templates', getRoleTemplates, {
    revalidateOnFocus: false,
    revalidateOnReconnect: false,
    onError: (error: Error) => toast.error(error.message),
  });

export default useRoleTemplates;
