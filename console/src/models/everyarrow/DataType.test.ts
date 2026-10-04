import { describe, expect, it } from 'vitest';
import {
  DATA_TYPE_OPTIONS,
  DATA_TYPE_VALUES,
  dataTypeLabel,
} from './DataType';

describe('data type display options', () => {
  it('keeps every persisted data type available', () => {
    expect(DATA_TYPE_VALUES).toContain('XML');
    expect(DATA_TYPE_OPTIONS.map((option) => option.value)).toEqual([
      ...DATA_TYPE_VALUES,
    ]);
  });

  it('uses readable labels without splitting acronyms', () => {
    expect(dataTypeLabel('DateTimeWithTimeZone')).toBe(
      'Date and time with time zone'
    );
    expect(dataTypeLabel('UUID')).toBe('UUID');
    expect(dataTypeLabel('JSONB')).toBe('JSONB');
  });
});
