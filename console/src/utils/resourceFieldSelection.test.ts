import { describe, expect, it } from 'vitest';
import type { Field } from '../models/everyarrow/Field';
import type { Resource } from '../models/everyarrow/Resource';
import { applyResourceFieldSelection } from './resourceFieldSelection';

const resource: Resource = {
  server: { id: 1, name: 'Test', type: 'Database', connectionDetails: {}, additionalProperties: null },
  serverType: { id: 1, name: 'Database' },
  resourceProperties: {},
  resourceID: 7,
  resourceName: 'person',
  fields: [],
  strategy: 'original',
};

const fields = [{ name: 'businessentityid' }] as Field[];

describe('orchestration resource field selection', () => {
  it('selects the parent resource when its first column is selected', () => {
    expect(applyResourceFieldSelection([], resource, fields, 'read')).toEqual([
      expect.objectContaining({
        resourceID: 7,
        strategy: 'read',
        fields,
      }),
    ]);
  });

  it('updates fields without duplicating an already selected resource', () => {
    const selected = { ...resource, fields: [{ name: 'old' }] as Field[] };

    expect(applyResourceFieldSelection([selected], resource, fields)).toEqual([
      expect.objectContaining({ resourceID: 7, fields }),
    ]);
  });

  it('does not select an unselected resource when no columns are selected', () => {
    expect(applyResourceFieldSelection([], resource, [])).toEqual([]);
  });
});
