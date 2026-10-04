import { describe, expect, it } from 'vitest';
import {
  MODEL_DIALECT_OPTIONS,
  modelDialectLabel,
  modelSourceLabel,
  modelWorkspaceTabs,
} from './ModelDisplay';

describe('model display terminology', () => {
  it('shows product labels without changing persisted dialects', () => {
    expect(modelDialectLabel('mssql')).toBe('Microsoft SQL Server');
    expect(MODEL_DIALECT_OPTIONS.map((option) => option.value)).toEqual([
      'postgresql',
      'mysql',
      'mssql',
    ]);
  });

  it('uses current source names', () => {
    expect(modelSourceLabel('dittoe_resource', null)).toBe('Saved connection');
    expect(modelSourceLabel(null, 'import')).toBe('Imported model');
    expect(modelSourceLabel('ddl', 'ddl')).toBe('SQL DDL');
  });

  it('does not expose the removed diagram workspace', () => {
    expect(modelWorkspaceTabs('connection').map((tab) => tab.value)).toEqual([
      'resources',
      'ddl',
      'schema',
      'relationships',
    ]);
    expect(modelWorkspaceTabs('ddl').map((tab) => tab.value)).not.toContain(
      'diagram'
    );
  });
});
