import { expect, it } from 'vitest';
import {
  configuredTableFunctions,
  deletionColumnOptions,
} from './softDeleteConfiguration';

it('rejects an empty service selection instead of allowing generation defaults', () => {
  expect(() => configuredTableFunctions('orders', [])).toThrow(
    'select at least one service'
  );
});

it('requires explicit distinct columns and omits stale policy for hard delete', () => {
  expect(() => configuredTableFunctions('orders', ['delete'])).toThrow(
    'orders'
  );
  const columns = { deleted_column: 'gone', deleted_at_column: 'gone_at' };
  expect(
    configuredTableFunctions('orders', ['delete', 'select_all'], columns)
  ).toEqual({ functions: ['delete', 'select_all'], soft_delete: columns });
  expect(configuredTableFunctions('orders', ['hard_delete'], columns)).toEqual([
    'hard_delete',
  ]);
  expect(() =>
    configuredTableFunctions('orders', ['delete', 'hard_delete'], columns)
  ).toThrow('either');
});

it('offers existing writable boolean and date columns with the required nullability', () => {
  const result = deletionColumnOptions(
    [
      { name: 'gone', dataType: 'Boolean', isNullable: false },
      { name: 'nullable_flag', dataType: 'Boolean', isNullable: true },
      { name: 'key', dataType: 'Boolean', isNullable: false },
      {
        name: 'generated',
        dataType: 'Boolean',
        isNullable: false,
        is_generated: true,
      },
      { name: 'gone_at', dataType: 'DateTime', isNullable: true },
      { name: 'required_date', dataType: 'Date', isNullable: false },
    ],
    ['key']
  );
  expect(result.flags.map((field) => field.name)).toEqual(['gone']);
  expect(result.dates.map((field) => field.name)).toEqual(['gone_at']);
});

it('rejects conflicting write modes before submission', () => {
  expect(() =>
    configuredTableFunctions('orders', ['upsert', 'insert'])
  ).toThrow('not both');
  expect(() =>
    configuredTableFunctions('orders', ['upsert', 'update'])
  ).toThrow('not both');
});
