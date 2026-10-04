type ExecutionRecord = {
  id?: unknown;
  execution_id?: unknown;
  start_at?: unknown;
  successful?: unknown;
  statistics?: unknown;
  details?: unknown;
  exception?: unknown;
  environment?: unknown;
  user?: unknown;
  user_id?: unknown;
  orchestration_id?: unknown;
  group_execution_id?: unknown;
  pipeline_execution_id?: unknown;
};

type JobRecord = {
  application?: unknown;
  system?: unknown;
  job?: unknown;
  executions?: unknown;
};

export type ServiceActivity = {
  id: string;
  application: string;
  system: string;
  job: string;
  startedAt: string;
  startedAtLabel: string;
  failed: boolean;
  details: string;
  environment: string;
  user: string;
  orchestrationId: string;
  groupExecutionId: string;
  pipelineExecutionId: string;
};

export type ActivityBucket = {
  key: string;
  label: string;
  successful: number;
  failed: number;
  total: number;
};

function text(value: unknown, fallback: string) {
  return typeof value === 'string' && value.trim() ? value : fallback;
}

function formatDate(value: string) {
  if (!value) return 'Unknown';
  const normalized = /(?:Z|[+-]\d\d:\d\d)$/.test(value) ? value : `${value}Z`;
  const date = new Date(normalized);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString();
}

function formatDetails(execution: ExecutionRecord) {
  const details: Record<string, unknown> = {};
  if (execution.exception) details.exception = execution.exception;
  if (
    execution.details != null &&
    (typeof execution.details !== 'object' ||
      Object.keys(execution.details).length > 0)
  ) {
    details.details = execution.details;
  }
  if (
    execution.statistics != null &&
    (typeof execution.statistics !== 'object' ||
      Object.keys(execution.statistics).length > 0)
  ) {
    details.statistics = execution.statistics;
  }
  return Object.keys(details).length ? JSON.stringify(details, null, 2) : '';
}

function metadataValue(execution: ExecutionRecord, key: keyof ExecutionRecord) {
  const direct = execution[key];
  if (typeof direct === 'string') return direct;
  if (
    execution.statistics &&
    typeof execution.statistics === 'object' &&
    !Array.isArray(execution.statistics)
  ) {
    const nested = (execution.statistics as Record<string, unknown>)[key];
    if (typeof nested === 'string') return nested;
  }
  return '';
}

export function normalizeServiceActivity(value: unknown): ServiceActivity[] {
  if (!Array.isArray(value)) return [];

  const activity = value.flatMap((rawJob, jobIndex) => {
    if (!rawJob || typeof rawJob !== 'object') return [];
    const job = rawJob as JobRecord;
    const executions = Array.isArray(job.executions) ? job.executions : [];

    return executions.flatMap((rawExecution, executionIndex) => {
      if (!rawExecution || typeof rawExecution !== 'object') return [];
      const execution = rawExecution as ExecutionRecord;
      const startedAt = text(execution.start_at, '');
      const jobName = text(job.job, 'Unknown service');

      return [
        {
          id: text(
            execution.id ?? execution.execution_id,
            `${jobName}-${startedAt || jobIndex}-${executionIndex}`
          ),
          application: text(job.application, 'Unknown application'),
          system: text(job.system, 'Unknown system'),
          job: jobName,
          startedAt,
          startedAtLabel: formatDate(startedAt),
          failed: execution.successful === false,
          details: formatDetails(execution),
          environment: metadataValue(execution, 'environment'),
          user:
            metadataValue(execution, 'user') ||
            metadataValue(execution, 'user_id'),
          orchestrationId: metadataValue(execution, 'orchestration_id'),
          groupExecutionId: metadataValue(execution, 'group_execution_id'),
          pipelineExecutionId: metadataValue(
            execution,
            'pipeline_execution_id'
          ),
        },
      ];
    });
  });

  return activity.sort((left, right) =>
    right.startedAt.localeCompare(left.startedAt)
  );
}

export function buildActivityBuckets(
  activity: ServiceActivity[]
): ActivityBucket[] {
  const buckets = new Map<string, ActivityBucket>();

  activity.forEach((entry) => {
    if (!entry.startedAt) return;
    const key = entry.startedAt.slice(0, 13);
    const existing = buckets.get(key) ?? {
      key,
      label: formatDate(`${key}:00:00`),
      successful: 0,
      failed: 0,
      total: 0,
    };
    existing.total += 1;
    if (entry.failed) existing.failed += 1;
    else existing.successful += 1;
    buckets.set(key, existing);
  });

  return [...buckets.values()]
    .sort((left, right) => left.key.localeCompare(right.key))
    .slice(-12);
}
