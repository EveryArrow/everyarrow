import useSWR, { type ScopedMutator } from 'swr';
import { toast } from 'sonner';
import { getProject, listProjects } from './projectService';

const PROJECT_LIST_KEY = 'platform-projects';

export const projectListKey = (includeArchived: boolean) => [
  PROJECT_LIST_KEY,
  includeArchived,
];

export const refreshProjectCaches = async (
  mutateCache: ScopedMutator,
  projectId?: string
) => {
  await mutateCache((key) => Array.isArray(key) && key[0] === PROJECT_LIST_KEY);
  if (projectId) {
    await mutateCache(['platform-project', projectId]);
  }
};

export function useProjects(includeArchived = false) {
  return useSWR(
    projectListKey(includeArchived),
    () => listProjects(includeArchived),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );
}

export function useProject(projectId?: string) {
  return useSWR(
    projectId ? ['platform-project', projectId] : null,
    () => getProject(projectId as string),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );
}
