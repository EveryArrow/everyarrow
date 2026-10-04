import type { FilterSettings } from '../models/Perch';

export interface ProjectRun {
  execution_id: string;
  project_id: string;
  job_id: string;
  parent_execution_id: string | null;
  job_name: string;
  application_name: string;
  system_name: string;
  start_time: string;
  end_time: string | null;
  duration_ms: number | null;
  status: 'RUNNING' | 'FAILED' | 'SUCCEEDED';
  exception: string | null;
  runtime_env: string | null;
  traffic_classification:
    | 'customer_workload'
    | 'platform_internal'
    | 'unclassified';
  statistics: Record<string, unknown> | null;
  retained_history: boolean;
}

export interface ProjectMetrics {
  project_id: string;
  total_runs: number;
  running_runs: number;
  failed_runs: number;
  successful_runs: number;
  success_rate: number;
  rows: number;
  bytes: number;
  average_duration_ms: number | null;
  latest_start_time: string | null;
}

export interface ProjectRunLogs {
  execution_id: string;
  project_id: string;
  job_id: string;
  job_name: string;
  application_name: string;
  system_name: string;
  start_time: string;
  end_time: string | null;
  exception: string | null;
  runtime_env: string | null;
  traffic_classification: ProjectRun['traffic_classification'];
  statistics: Record<string, unknown> | null;
  retained_history: boolean;
  messages: unknown[];
}

export const buildProjectOperationsScope = (
  projectId: string,
  filterSettings: FilterSettings
): Record<string, unknown> => ({
  project_id: projectId,
  start_time: filterSettings.start_date || null,
  end_time: filterSettings.end_date || null,
  hide_internal_traffic: filterSettings.hide_internal_traffic ?? true,
});

export const buildProjectRunsParams = (
  projectId: string,
  filterSettings: FilterSettings,
  limit = 200,
  offset = 0
): Record<string, unknown> => ({
  ...buildProjectOperationsScope(projectId, filterSettings),
  limit,
  offset,
});

export const buildProjectLogsParams = (
  projectId: string,
  executionId: string,
  limit = 1000
): Record<string, unknown> => ({
  project_id: projectId,
  execution_id: executionId,
  limit,
});

const requireRecord = (
  value: unknown,
  label: string
): Record<string, unknown> => {
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new Error(`${label} returned an invalid response.`);
  }
  return value as Record<string, unknown>;
};

export const requireProjectRuns = (
  projectId: string,
  value: unknown
): ProjectRun[] => {
  if (!Array.isArray(value)) {
    throw new Error('Project runs returned an invalid response.');
  }
  const runs = value as ProjectRun[];
  if (runs.some((run) => run.project_id !== projectId)) {
    throw new Error('Project run correlation returned cross-project data.');
  }
  return runs;
};

export const requireProjectMetrics = (
  projectId: string,
  value: unknown
): ProjectMetrics => {
  const metrics = requireRecord(
    value,
    'Project metrics'
  ) as unknown as ProjectMetrics;
  if (metrics.project_id !== projectId) {
    throw new Error('Project metric correlation returned cross-project data.');
  }
  return metrics;
};

export const requireProjectLogs = (
  projectId: string,
  executionId: string,
  value: unknown
): ProjectRunLogs => {
  const logs = requireRecord(
    value,
    'Project logs'
  ) as unknown as ProjectRunLogs;
  if (logs.project_id !== projectId || logs.execution_id !== executionId) {
    throw new Error('Project log correlation returned cross-project data.');
  }
  return {
    ...logs,
    messages: Array.isArray(logs.messages) ? logs.messages : [],
  };
};

export interface LatestExecutionGridGroup {
  unit_id: string;
  parent_unit_id: null;
  unit_type: 'job';
  name: string;
  application: string;
  system: string;
  children: LatestExecutionGridGroup[];
  executions: Array<{
    execution_number: number;
    execution_id: string;
    start_at: string;
    end_at: string | null;
    successful: boolean;
    statistics: Record<string, unknown> | null;
    exception: string | null;
    runtime_environment: string | null;
    detailsUrl: string;
  }>;
}

export const projectRunLogsHref = (
  projectId: string,
  executionId: string
): string => {
  const params = new URLSearchParams({
    execution_id: executionId,
    node: 'logs',
    tabs: 'overview,runs,logs',
    active_tab: 'logs',
  });
  return `/projects/${encodeURIComponent(projectId)}?${params.toString()}`;
};

export const groupProjectRunsForGrid = (
  projectId: string,
  runs: ProjectRun[]
): LatestExecutionGridGroup[] => {
  const groups = new Map<string, LatestExecutionGridGroup>();
  runs.forEach((run) => {
    const key = run.job_id;
    const group = groups.get(key) || {
      unit_id: run.job_id,
      parent_unit_id: null,
      unit_type: 'job' as const,
      name: run.job_name,
      application: run.application_name,
      system: run.system_name,
      children: [],
      executions: [],
    };
    group.executions.push({
      execution_number: group.executions.length + 1,
      execution_id: run.execution_id,
      start_at: run.start_time,
      end_at: run.end_time,
      successful: run.status === 'SUCCEEDED',
      statistics: run.statistics,
      exception: run.exception,
      runtime_environment: run.runtime_env,
      detailsUrl: projectRunLogsHref(projectId, run.execution_id),
    });
    groups.set(key, group);
  });
  return [...groups.values()];
};
