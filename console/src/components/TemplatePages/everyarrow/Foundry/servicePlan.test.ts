import { expect, it } from 'vitest';
import {
  resourceRelationships,
  servicePlanLabels,
  resolveServiceFunctions,
  countServiceProcedures,
} from './servicePlan';

it('lists one operation per relationship, including a composite foreign key', () => {
  const relationships = [
    {
      columns: ['tenant_id', 'customer_id'],
      references: {
        schema: 'sales',
        table: 'customer',
        columns: ['tenant_id', 'id'],
      },
    },
    {
      columns: ['owner_id'],
      references: { schema: 'sales', table: 'customer', columns: ['id'] },
    },
  ];
  expect(resourceRelationships(JSON.stringify(relationships))).toEqual(
    relationships
  );
  expect(servicePlanLabels(['select_by_fk'], relationships)).toEqual([
    'Select by sales.customer (tenant_id, customer_id)',
    'Select by sales.customer (owner_id)',
  ]);
});
it('rejects malformed relationship metadata without inventing relationships', () => {
  expect(resourceRelationships('bad json')).toEqual([]);
  expect(resourceRelationships('[{"columns":["id"],"references":{}}]')).toEqual(
    []
  );
});
it('adapts only requested Upsert and preserves explicit write-off', () => {
  expect(
    resolveServiceFunctions(
      ['upsert', 'hard_delete'],
      ['insert', 'update', 'hard_delete']
    )
  ).toEqual(['hard_delete', 'insert', 'update']);
  expect(
    resolveServiceFunctions(
      ['upsert', 'select_all'],
      ['insert', 'select_all', 'count']
    )
  ).toEqual(['select_all', 'insert']);
  expect(
    resolveServiceFunctions(
      ['upsert', 'hard_delete', 'select_all'],
      ['select_all', 'count']
    )
  ).toEqual(['select_all']);
  expect(
    resolveServiceFunctions(['select_all'], ['insert', 'update', 'select_all'])
  ).toEqual(['select_all']);
});
it('counts composite FK groups once per type, matching SQL generation deduplication', () => {
  const relationship = {
    columns: ['tenant', 'id'],
    references: {
      schema: 'public',
      table: 'parent',
      columns: ['tenant', 'id'],
    },
  };
  const result = countServiceProcedures([
    {
      key: 'child',
      functions: ['insert', 'update', 'select_by_fk', 'count_by_fk'],
      relationships: [relationship, relationship],
    },
  ]);
  expect(result.counts.insert).toBe(1);
  expect(result.counts.update).toBe(1);
  expect(result.counts.select_by_fk).toBe(1);
  expect(result.counts.count_by_fk).toBe(1);
  expect(result.total).toBe(4);
  expect(result.unknown.size).toBe(0);
});
it('does not fabricate totals when relationship metadata is missing', () => {
  const result = countServiceProcedures([
    {
      key: 'child',
      functions: ['select_all', 'select_by_fk'],
      relationships: [],
    },
  ]);
  expect(result.total).toBe(1);
  expect(result.unknown.has('select_by_fk')).toBe(true);
});
