import useSWR, { type ScopedMutator } from 'swr';
import { toast } from 'sonner';
import { listProjectConnections } from './projectConnectionService';

const PROJECT_CONNECTIONS_KEY = 'project-connections';

export const projectConnectionsKey = (projectId: string) => [
  PROJECT_CONNECTIONS_KEY,
  projectId,
];

export const refreshProjectConnectionCaches = async (
  mutateCache: ScopedMutator,
  projectId: string
) => {
  await mutateCache(projectConnectionsKey(projectId));
  await mutateCache(
    (key) => Array.isArray(key) && key[0] === 'get_customer_servers'
  );
};

export const useProjectConnections = (projectId: string) =>
  useSWR(
    projectId ? projectConnectionsKey(projectId) : null,
    () => listProjectConnections(projectId),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );
