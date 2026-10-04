import { expect, it } from 'vitest';
import { reusableFieldResult } from './fieldDiscoveryCache';

const reference = {
  customer_server_id: 91,
  resource_name: 'Orders',
  identity_properties: { schema: 'Sales' },
};
const value = {
  contract_version: 1,
  resource_reference: reference,
  fields: [{ name: 'id', data_type: 'Integer', nullable: false }],
  discoveredAt: 2000,
};

it('reuses only successful fresh metadata from this session and exact identity', () => {
  expect(
    reusableFieldResult(value, reference, 1000, 3000)?.fields[0].name
  ).toBe('id');
  expect(reusableFieldResult(value, reference, 2001, 3000)).toBeUndefined();
  expect(reusableFieldResult(value, reference, 1000, 123000)).toBeUndefined();
  expect(reusableFieldResult(value, reference, 1000, 1999)).toBeUndefined();
  expect(
    reusableFieldResult(
      value,
      { ...reference, identity_properties: { schema: 'Other' } },
      1000,
      3000
    )
  ).toBeUndefined();
  expect(
    reusableFieldResult({ ...value, fields: 'failed' }, reference, 1000, 3000)
  ).toBeUndefined();
  expect(
    reusableFieldResult({ ...value, fields: [] }, reference, 1000, 3000)
  ).toBeUndefined();
  expect(
    reusableFieldResult({ ...value, discoveredAt: NaN }, reference, 1000, 3000)
  ).toBeUndefined();
});
