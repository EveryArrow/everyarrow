import { describe, expect, it } from 'vitest';
import {
  buildPerchFilterOptions,
  normalizePerchFilterValue,
  perchFilterSelectValue,
  PERCH_FILTER_COPY,
} from './PerchFilterOptions';

describe('Perch filter display options', () => {
  it('uses the canonical application and system terminology', () => {
    expect(PERCH_FILTER_COPY.environment.label).toBe('Deployment');
    expect(PERCH_FILTER_COPY.application_name.label).toBe('Application');
    expect(PERCH_FILTER_COPY.system_name.label).toBe('System');
  });

  it('represents the all option without persisting a display label', () => {
    expect(
      buildPerchFilterOptions(['Beta', 'Alpha', 'Beta'], 'All applications')
    ).toEqual([
      { value: '', label: 'All applications' },
      { value: 'Alpha', label: 'Alpha' },
      { value: 'Beta', label: 'Beta' },
    ]);
    expect(normalizePerchFilterValue('')).toBeNull();
    expect(normalizePerchFilterValue('All')).toBeNull();
    expect(normalizePerchFilterValue('Alpha')).toBe('Alpha');
    expect(perchFilterSelectValue(null)).toBe('');
  });
});
