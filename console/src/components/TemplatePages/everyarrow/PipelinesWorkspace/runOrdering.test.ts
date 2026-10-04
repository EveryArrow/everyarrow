import { expect, it } from 'vitest';
import { comparePipelineRuns } from './runOrdering';
import type { DagNode } from '../../../../types/pipeline';

it('sorts running first and preserves deterministic identity within status groups', () => {
  const nodes = [
    { id: '1', data: { label: 'A', status: 'SUCCESSFUL' } },
    { id: '2', data: { label: 'Z', status: 'RUNNING' } },
    { id: '3', data: { label: 'B', status: 'RUNNING' } },
    { id: '4', data: { label: 'C', status: 'PENDING' } },
  ] as DagNode[];
  expect([...nodes].sort(comparePipelineRuns).map(node => node.id)).toEqual(['3', '2', '4', '1']);
  expect(nodes[0].id).toBe('1');
});
