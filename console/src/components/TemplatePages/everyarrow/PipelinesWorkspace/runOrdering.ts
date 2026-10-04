import type { DagNode } from '../../../../types/pipeline';

export function comparePipelineRuns(a: DagNode, b: DagNode): number {
  const rank = (status?: string) => {
    if (status === 'RUNNING' || status === 'IN_PROGRESS') return 0;
    if (status === 'PROVISIONING' || status === 'QUEUED') return 1;
    if (status === 'WAITING' || status === 'PENDING') return 2;
    return 3;
  };
  return rank(a.data.status) - rank(b.data.status)
    || (a.data.label || '').localeCompare(b.data.label || '') || a.id.localeCompare(b.id);
}
