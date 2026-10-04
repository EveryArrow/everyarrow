import type { PipelineStatus } from '../types/pipeline';

export const CANONICAL_EXECUTION_STATUSES = [
  'PENDING',
  'QUEUED',
  'PROVISIONING',
  'RUNNING',
  'SUCCESSFUL',
  'COMPLETED_WITH_ERRORS',
  'FAILED',
  'TIMED_OUT',
  'CANCELLED',
] as const;

export type CanonicalExecutionStatus =
  (typeof CANONICAL_EXECUTION_STATUSES)[number];

const LEGACY_STATUS_ALIASES: Record<string, CanonicalExecutionStatus> = {
  WAITING: 'PROVISIONING',
  IN_PROGRESS: 'RUNNING',
  HEARTBEAT: 'RUNNING',
  COMPLETED: 'SUCCESSFUL',
  SUCCESS: 'SUCCESSFUL',
  ERROR: 'FAILED',
};

export const TERMINAL_EXECUTION_STATUSES = new Set<CanonicalExecutionStatus>([
  'SUCCESSFUL',
  'COMPLETED_WITH_ERRORS',
  'FAILED',
  'TIMED_OUT',
  'CANCELLED',
]);

const STATUS_PHASE: Record<CanonicalExecutionStatus, number> = {
  PENDING: 0,
  QUEUED: 1,
  PROVISIONING: 2,
  RUNNING: 3,
  SUCCESSFUL: 4,
  COMPLETED_WITH_ERRORS: 4,
  FAILED: 4,
  TIMED_OUT: 4,
  CANCELLED: 4,
};

export function normalizeExecutionStatus(
  status?: string | null
): CanonicalExecutionStatus {
  const normalized = (status || 'PENDING').trim().toUpperCase();
  if (normalized in LEGACY_STATUS_ALIASES) {
    return LEGACY_STATUS_ALIASES[normalized];
  }
  return CANONICAL_EXECUTION_STATUSES.includes(
    normalized as CanonicalExecutionStatus
  )
    ? (normalized as CanonicalExecutionStatus)
    : 'PENDING';
}

export function shouldAcceptExecutionStatus(
  current?: PipelineStatus | null,
  incoming?: PipelineStatus | null
) {
  const currentStatus = normalizeExecutionStatus(current);
  const incomingStatus = normalizeExecutionStatus(incoming);

  if (TERMINAL_EXECUTION_STATUSES.has(currentStatus)) {
    return currentStatus === incomingStatus;
  }
  return STATUS_PHASE[incomingStatus] >= STATUS_PHASE[currentStatus];
}

export function deriveGroupExecutionStatus(statuses: Array<string | null>) {
  const normalized = statuses.map(normalizeExecutionStatus);
  if (normalized.length === 0) return 'PENDING' as const;
  if (normalized.includes('RUNNING')) return 'RUNNING' as const;
  if (normalized.includes('PROVISIONING')) return 'PROVISIONING' as const;
  if (normalized.includes('QUEUED')) return 'QUEUED' as const;
  if (normalized.includes('PENDING')) return 'PENDING' as const;
  if (
    normalized.some((status) =>
      ['FAILED', 'TIMED_OUT', 'CANCELLED'].includes(status)
    ) &&
    normalized.some((status) =>
      ['SUCCESSFUL', 'COMPLETED_WITH_ERRORS'].includes(status)
    )
  ) {
    return 'COMPLETED_WITH_ERRORS' as const;
  }
  if (normalized.includes('COMPLETED_WITH_ERRORS')) {
    return 'COMPLETED_WITH_ERRORS' as const;
  }
  if (normalized.includes('FAILED')) return 'FAILED' as const;
  if (normalized.includes('TIMED_OUT')) return 'TIMED_OUT' as const;
  if (normalized.includes('CANCELLED')) return 'CANCELLED' as const;
  return 'SUCCESSFUL' as const;
}

export function countExecutionStatuses(statuses: Array<string | null>) {
  return statuses.reduce<Record<CanonicalExecutionStatus, number>>(
    (counts, status) => {
      counts[normalizeExecutionStatus(status)] += 1;
      return counts;
    },
    Object.fromEntries(
      CANONICAL_EXECUTION_STATUSES.map((status) => [status, 0])
    ) as Record<CanonicalExecutionStatus, number>
  );
}
