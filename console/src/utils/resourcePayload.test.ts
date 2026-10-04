import { describe, expect, it } from 'vitest';
import { unwrapResourceFieldList } from './resourcePayload';

describe('resource payload parsing', () => {
  const fields = [{ name: 'businessentityid', dataType: 'INTEGER' }];

  it('accepts direct and wrapped field lists from the ServiceCall boundary', () => {
    expect(unwrapResourceFieldList(fields)).toEqual(fields);
    expect(unwrapResourceFieldList({ fields })).toEqual(fields);
    expect(
      unwrapResourceFieldList({
        body: { data: JSON.stringify({ columns: fields }) },
      })
    ).toEqual(fields);
  });

  it('surfaces backend field-discovery failures', () => {
    expect(() =>
      unwrapResourceFieldList({ success: false, message: 'Discovery failed' })
    ).toThrow('Discovery failed');
  });
});
