import { describe, expect, it } from 'vitest';
import {
  BEHAVIOR_TYPE_OPTIONS,
  BEHAVIOR_TYPE_VALUES,
  behaviorTypeLabel,
} from './BehaviorType';

describe('behavior type display options', () => {
  it('uses the canonical persisted behavior values', () => {
    expect(BEHAVIOR_TYPE_VALUES).toContain('Retry');
    expect(BEHAVIOR_TYPE_VALUES).toContain('ExternalWidget');
    expect(BEHAVIOR_TYPE_VALUES).toContain('Cache');
    expect(BEHAVIOR_TYPE_VALUES).not.toContain('PipleRetry');
    expect(BEHAVIOR_TYPE_OPTIONS.map((option) => option.value)).toEqual([
      ...BEHAVIOR_TYPE_VALUES,
    ]);
  });

  it('shows domain-oriented labels without changing values', () => {
    expect(behaviorTypeLabel('DQRuleChecks')).toBe(
      'Data quality rule checks'
    );
    expect(behaviorTypeLabel('lineageTracking')).toBe('Lineage tracking');
    expect(behaviorTypeLabel('TargetInsertUpdate')).toBe(
      'Target insert or update'
    );
  });
});
