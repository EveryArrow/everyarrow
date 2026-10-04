import useSWR from 'swr';
import { toast } from 'sonner';
import {
  getProjectPipeline,
  listProjectOrchestrations,
  listProjectPipelines,
} from './projectDittoeService';

export const projectOrchestrationsKey = (projectId: string) => [
  'project-orchestrations',
  projectId,
];

export const projectPipelinesKey = (projectId: string) => [
  'project-pipelines',
  projectId,
];

export const useProjectOrchestrations = (projectId?: string) =>
  useSWR(
    projectId ? projectOrchestrationsKey(projectId) : null,
    () => listProjectOrchestrations(projectId as string),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );

export const useProjectPipelines = (projectId?: string) =>
  useSWR(
    projectId ? projectPipelinesKey(projectId) : null,
    () => listProjectPipelines(projectId as string),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );

export const useProjectPipeline = (projectId: string, pipelineId?: string) =>
  useSWR(
    pipelineId ? ['project-pipeline', projectId, pipelineId] : null,
    () => getProjectPipeline(projectId, pipelineId as string),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );
