import useSWR from 'swr';
import { sendQuery } from '../hooks/useBackend';
import type { FilterSettings } from '../models/Perch';
import { unwrapResponse } from '../utils/unwrapResponse';
import {
  buildProjectLogsParams,
  buildProjectOperationsScope,
  buildProjectRunsParams,
  requireProjectLogs,
  requireProjectMetrics,
  requireProjectRuns,
  type ProjectMetrics,
  type ProjectRun,
  type ProjectRunLogs,
} from './projectOperations';

const PROJECT_OPERATIONS_SERVICES = {
  runs: 'get_project_runs',
  logs: 'get_project_logs',
  metrics: 'get_project_metrics',
} as const;

const query = async (type: string, params: Record<string, unknown>) =>
  unwrapResponse(await sendQuery(null, { type, params }));

const requireQueryParams = (value: unknown): Record<string, unknown> => {
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new Error('Project Operations request parameters are invalid.');
  }
  return value as Record<string, unknown>;
};

export const useProjectRuns = (projectId: string, filters: FilterSettings) => {
  const params = buildProjectRunsParams(projectId, filters);
  return useSWR<ProjectRun[]>(
    [PROJECT_OPERATIONS_SERVICES.runs, params],
    ([type, requestParams]) =>
      query(type, requireQueryParams(requestParams)).then((value) =>
        requireProjectRuns(projectId, value)
      ),
    { revalidateOnFocus: false, revalidateOnReconnect: false }
  );
};

export const useProjectMetrics = (
  projectId: string,
  filters: FilterSettings
) => {
  const params = buildProjectOperationsScope(projectId, filters);
  return useSWR<ProjectMetrics>(
    [PROJECT_OPERATIONS_SERVICES.metrics, params],
    ([type, requestParams]) =>
      query(type, requireQueryParams(requestParams)).then((value) =>
        requireProjectMetrics(projectId, value)
      ),
    { revalidateOnFocus: false, revalidateOnReconnect: false }
  );
};

export const useProjectLogs = (projectId: string, executionId: string | null) =>
  useSWR<ProjectRunLogs>(
    executionId
      ? [
          PROJECT_OPERATIONS_SERVICES.logs,
          buildProjectLogsParams(projectId, executionId),
        ]
      : null,
    ([type, requestParams]) =>
      query(type, requireQueryParams(requestParams)).then((value) =>
        requireProjectLogs(projectId, executionId as string, value)
      ),
    { revalidateOnFocus: false, revalidateOnReconnect: false }
  );
