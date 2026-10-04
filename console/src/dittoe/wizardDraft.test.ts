import { describe, expect, it } from 'vitest';
import type { Field } from '../models/everyarrow/Field';
import type { Server } from '../models/everyarrow/Server';
import type { Resource } from '../models/everyarrow/Resource';
import { serverResourceDetailRefreshKey } from './detailRefresh';
import {
  applyDittoeFieldSelection,
  resourceSelectionKey,
  toWizardResource,
  wizardDraftSource,
} from './wizardDraft';

const server = {
  id: 0,
  name: 'Saved connection',
  type: 'Database',
  connectionDetails: { password: 'must-not-enter-draft' },
  additionalProperties: null,
} as Server;
const fields = [
  { name: 'OrderID', dataType: 'Integer', isNullable: false },
  { name: 'Name', dataType: 'String', isNullable: true },
] as Field[];

const resource = (schema: string) =>
  toWizardResource(
    {
      reference: {
        customer_server_id: 91,
        resource_name: 'Orders',
        identity_properties: { schema },
      },
      properties: { schema },
    },
    server,
    17,
    'legacy.ReadStrategy'
  );

describe('DITTOE wizard draft resource selection', () => {
  it('updates same-name resources in different locations independently', () => {
    const sales = resource('Sales');
    const archive = resource('Archive');
    const selected = applyDittoeFieldSelection(
      applyDittoeFieldSelection([], sales, [fields[0]], 'EXPLICIT'),
      archive,
      [fields[1]],
      'EXPLICIT'
    );
    expect(resourceSelectionKey(sales)).not.toBe(resourceSelectionKey(archive));
    expect(selected.map(resourceSelectionKey)).toEqual([
      resourceSelectionKey(sales),
      resourceSelectionKey(archive),
    ]);
    expect(selected.map((item) => item.fields[0]?.name)).toEqual([
      'OrderID',
      'Name',
    ]);
  });

  it('keeps ALL distinct from an explicit list containing every field', () => {
    const all = applyDittoeFieldSelection(
      [],
      resource('Sales'),
      fields,
      'ALL'
    )[0];
    const explicit = applyDittoeFieldSelection(
      [],
      resource('Sales'),
      fields,
      'EXPLICIT'
    )[0];
    expect(
      wizardDraftSource(all as ReturnType<typeof resource>).field_selection
    ).toEqual({
      mode: 'ALL',
      field_names: [],
    });
    expect(
      wizardDraftSource(explicit as ReturnType<typeof resource>).field_selection
    ).toEqual({ mode: 'EXPLICIT', field_names: ['OrderID', 'Name'] });
    expect(serverResourceDetailRefreshKey([all])).not.toBe(
      serverResourceDetailRefreshKey([explicit])
    );
  });

  it('refreshes legacy Models detail state when selected fields change', () => {
    const legacy = {
      ...resource('Sales'),
      dittoe: undefined,
      fields: [fields[0]],
    } as unknown as Resource;
    const changed = { ...legacy, fields };
    expect(serverResourceDetailRefreshKey([legacy])).not.toBe(
      serverResourceDetailRefreshKey([changed])
    );
  });

  it('produces source draft intent without credentials or executable strategy paths', () => {
    const selected = applyDittoeFieldSelection(
      [],
      resource('Sales'),
      [fields[0]],
      'EXPLICIT'
    )[0];
    const source = wizardDraftSource(selected as ReturnType<typeof resource>);
    expect(source).toEqual({
      resource_reference: {
        customer_server_id: 91,
        resource_name: 'Orders',
        identity_properties: { schema: 'Sales' },
      },
      field_selection: { mode: 'EXPLICIT', field_names: ['OrderID'] },
      strategy_id: 17,
    });
    expect(JSON.stringify(source)).not.toContain('password');
    expect(JSON.stringify(source)).not.toContain('legacy.ReadStrategy');
  });
});
