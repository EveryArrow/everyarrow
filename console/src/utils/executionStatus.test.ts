import { describe, expect, it } from 'vitest';
import {
  countExecutionStatuses,
  deriveGroupExecutionStatus,
  normalizeExecutionStatus,
  shouldAcceptExecutionStatus,
} from './executionStatus';

describe('execution status contract', () => {
  it('normalizes legacy states at the boundary', () => {
    expect(normalizeExecutionStatus('WAITING')).toBe('PROVISIONING');
    expect(normalizeExecutionStatus('IN_PROGRESS')).toBe('RUNNING');
    expect(normalizeExecutionStatus('HEARTBEAT')).toBe('RUNNING');
  });

  it('does not regress a terminal persisted state', () => {
    expect(shouldAcceptExecutionStatus('FAILED', 'RUNNING')).toBe(false);
    expect(shouldAcceptExecutionStatus('RUNNING', 'FAILED')).toBe(true);
  });

  it('derives a group state and explanatory counts', () => {
    expect(
      deriveGroupExecutionStatus(['SUCCESSFUL', 'RUNNING', 'PENDING'])
    ).toBe('RUNNING');
    const counts = countExecutionStatuses(['HEARTBEAT', 'WAITING', 'PENDING']);
    expect(counts.RUNNING).toBe(1);
    expect(counts.PROVISIONING).toBe(1);
    expect(counts.PENDING).toBe(1);
  });
});
