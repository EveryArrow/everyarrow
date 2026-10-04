import { expect, it } from 'vitest';
import { ALL_FUNCTIONS } from './functionTypes';
import { supportedFoundryFunctions } from './resourceFunctionCapabilities';

it('excludes upsert for database-owned keys but retains ordinary key lookups and updates', () => {
  const resourceProperties = { constraintMetadata: 'jdbc', primaryKeys: 'tenant_id,id',
    databaseOwnedColumns: 'id,created_at', resourceType: 'TABLE' };
  expect(supportedFoundryFunctions({ resourceProperties }, ['upsert', 'insert', 'select_one', 'update']))
    .toEqual(['insert', 'select_one', 'update']);
});

it('does not offer key-based writes or lookups for a known keyless table', () => {
  const available = supportedFoundryFunctions({ resourceProperties: {
    constraintMetadata: 'jdbc', resourceType: 'TABLE', primaryKeys: '', foreignKeys: '',
  } }, ALL_FUNCTIONS);
  expect(available).toEqual(['insert', 'select_all', 'count']);
});

it('retains upsert for a table with a known primary key and excludes it from views', () => {
  const properties = { constraintMetadata: 'jdbc', primaryKeys: 'id', foreignKeys: '' };
  expect(supportedFoundryFunctions({ resourceProperties: { ...properties, resourceType: 'TABLE' } }, ['upsert'])).toEqual(['upsert']);
  expect(supportedFoundryFunctions({ resourceProperties: { ...properties, resourceType: 'VIEW' } }, ALL_FUNCTIONS)).toEqual(['select_all', 'count']);
});
