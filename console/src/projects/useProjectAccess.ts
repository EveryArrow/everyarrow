import useSWR from 'swr';
import { toast } from 'sonner';
import { loadProjectSecurity } from './projectAccessService';

export const projectAccessKey = (projectId: string) => [
  'project-security',
  projectId,
];

export function useProjectAccess(projectId?: string) {
  return useSWR(
    projectId ? projectAccessKey(projectId) : null,
    () => loadProjectSecurity(projectId as string),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );
}
