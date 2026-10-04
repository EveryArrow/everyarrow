import { prepareWizardMappings } from './prepareWizardMappings';
import { vi } from 'vitest';
import { describe, expect, it } from 'vitest';
import { applySharedDataset, sharedDataset } from './sharedDataset';
import type { Resource } from '../models/everyarrow/Resource';
import type { DittoeResourceDiscovery } from './discoveryContract';
import {
  applyDiscoveredSourceFields,
  buildDittoeWizardDraft,
  reconcileDittoeResourceMappings,
  validateDittoeResourceMappings,
  type DittoeResourceMapping,
} from './targetMapping';
import type { DittoeWizardResource } from './wizardDraft';

const source = (
  resourceName = 'Orders',
  fieldNames: string[] = []
): DittoeWizardResource =>
  ({
    resourceID: 1,
    resourceName,
    fields: [],
    resourceProperties: { schema: 'Sales' },
    dittoe: {
      key: JSON.stringify([91, resourceName, [['schema', 'Sales']]]),
      reference: {
        customer_server_id: 91,
        resource_name: resourceName,
        identity_properties: { schema: 'Sales' },
      },
      strategyId: 7,
      fieldSelection: {
        mode: fieldNames.length ? 'EXPLICIT' : 'ALL',
        fieldNames,
      },
    },
  }) as unknown as DittoeWizardResource;

const discovery = (
  requiredProperties: Array<{
    key: string;
    display_name: string;
    input_type: 'TEXT' | 'SELECT';
    options?: string[];
    required: boolean;
  }>,
  resources: DittoeResourceDiscovery['resources'] = []
): DittoeResourceDiscovery => ({
  contract_version: 1,
  connection: {
    customer_server_id: 92,
    supported_server_id: 20,
    name: 'Target',
    fads_type: 'Database',
  },
  role: 'TARGET',
  capabilities: {
    resource_catalog: true,
    resource_fields: true,
    resource_presentation: true,
    orchestration_metadata: false,
    resource_dependencies: false,
    merge_properties: false,
    new_target_definition: true,
  },
  presentation: {
    resource_name_label: 'Target name',
    resource_properties: [],
    identity_property_keys: ['schema'],
  },
  strategy: { default_id: 8, options: [{ id: 8, name: 'Insert' }] },
  target_definition: {
    resource_name_label: 'Target name',
    required_properties: requiredProperties,
  },
  resources,
});

const complete = (
  mapping: DittoeResourceMapping,
  properties: Record<string, string>
): DittoeResourceMapping => ({
  ...applyDiscoveredSourceFields(mapping, ['OrderID', 'CustomerName']),
  target: {
    mode: 'DEFINE',
    resourceName: 'Exports/Orders.CSV',
    resourceProperties: properties,
    strategyId: 8,
  },
  fieldMappings: [
    { sourceFieldName: 'OrderID', targetFieldName: 'OrderKey' },
    { sourceFieldName: 'CustomerName', targetFieldName: 'CustomerDisplayName' },
  ],
});

describe('DITTOE target mapping and draft', () => {
  it('allows a new prerequisite only with explicit creation settings from the connector', () => {
    const target = discovery([{ key: 'namespace', display_name: 'Namespace', input_type: 'SELECT', required: true, options: ['existing'] }]);
    target.target_definition!.creation = { policy_property: 'createNamespace', resource_property: 'namespace',
      required_properties: [{ key: 'region', display_name: 'Region', input_type: 'TEXT', required: true }] };
    const sources = [source()];
    const [initial] = reconcileDittoeResourceMappings([], sources, target);
    expect(validateDittoeResourceMappings([complete(initial, { namespace: 'new' })], sources, target).valid).toBe(false);
    expect(validateDittoeResourceMappings([complete(initial, { namespace: 'new', createNamespace: 'true' })], sources, target).valid).toBe(false);
    expect(validateDittoeResourceMappings([complete(initial, { namespace: 'new', createNamespace: 'true', region: 'region_one' })], sources, target).valid).toBe(true);
  });
  it('identifies the PostgreSQL table missing its schema and permits review once supplied', () => {
    const target = discovery([{ key: 'schema', display_name: 'Schema', input_type: 'TEXT', required: true }]);
    const sources = [source()];
    const [initial] = reconcileDittoeResourceMappings([], sources, target);
    const mapping = complete(initial, { schema: '' });
    expect(validateDittoeResourceMappings([mapping], sources, target)).toMatchObject({
      valid: false, clientEntryId: mapping.clientEntryId,
      message: 'Orders Pipeline: Schema is required.',
    });
    expect(validateDittoeResourceMappings([complete(initial, { schema: 'public' })], sources, target).valid).toBe(true);
  });

  it('accepts an empty dataset from connector choices and rejects invented names', () => {
    const target = discovery([]);
    target.presentation.identity_property_keys = ['dataset'];
    target.target_definition!.required_properties = [{ key: 'dataset', display_name: 'Dataset', input_type: 'SELECT', required: true, options: ['empty_dataset'] }];
    const sources = [source()];
    const [initial] = reconcileDittoeResourceMappings([], sources, target);
    expect(validateDittoeResourceMappings([complete(initial, { dataset: 'empty_dataset' })], sources, target).valid).toBe(true);
    expect(validateDittoeResourceMappings([complete(initial, { dataset: 'invented' })], sources, target).valid).toBe(false);
  });

  it('applies one dataset to every table and rematches only within that dataset', () => {
    const target = discovery([
      {
        key: 'dataset',
        display_name: 'Dataset',
        input_type: 'TEXT',
        required: true,
      },
    ]);
    target.presentation.identity_property_keys = ['dataset'];
    target.resources = ['old', 'new'].map((dataset) => ({
      reference: {
        customer_server_id: 92,
        resource_name: 'Orders',
        identity_properties: { dataset },
      },
      properties: { dataset },
    }));
    const sources = [source('Orders'), source('Customers')];
    const initial = reconcileDittoeResourceMappings([], sources, target);
    const next = applySharedDataset(initial, target, 'new', sources);
    expect(sharedDataset(next)).toBe('new');
    expect(next[0].target).toMatchObject({
      mode: 'EXISTING',
      resourceReference: { identity_properties: { dataset: 'new' } },
    });
    expect(next[1].target).toMatchObject({
      mode: 'DEFINE',
      resourceName: 'Customers',
      resourceProperties: { dataset: 'new' },
    });
    const renamed = {
      ...next[1],
      target: {
        mode: 'DEFINE' as const,
        resourceName: 'Renamed',
        resourceProperties: { dataset: 'new' },
        strategyId: 8,
      },
    };
    const changed = applySharedDataset(
      [next[0], renamed],
      target,
      'third',
      sources
    );
    expect(changed[1].target).toMatchObject({
      resourceName: 'Renamed',
      resourceProperties: { dataset: 'third' },
    });
    expect(changed[1].clientEntryId).toBe(renamed.clientEntryId);
    expect(changed[1].fieldMappings).toEqual(renamed.fieldMappings);
    expect(
      validateDittoeResourceMappings(
        applySharedDataset(changed, target, '', sources),
        sources,
        target
      ).valid
    ).toBe(false);
    expect(
      validateDittoeResourceMappings([next[0], changed[1]], sources, target)
        .valid
    ).toBe(false);
  });
  it('requires descriptor-owned properties and preserves a supplied BigQuery dataset', () => {
    const target = discovery([
      {
        key: 'dataset',
        display_name: 'Dataset',
        input_type: 'TEXT',
        required: true,
      },
    ]);
    const [initial] = reconcileDittoeResourceMappings(
      [],
      [source()],
      target,
      () => '40000000-0000-0000-0000-000000000004'
    );
    const empty = complete(initial, { dataset: '' });
    expect(validateDittoeResourceMappings([empty], [source()], target)).toEqual(
      {
        valid: false,
        message: 'Orders Pipeline: Dataset is required.',
        clientEntryId: empty.clientEntryId,
      }
    );

    const supplied = complete(initial, { dataset: 'Finance_2026' });
    const draft = buildDittoeWizardDraft({
      projectId: '20000000-0000-0000-0000-000000000002',
      name: 'User orchestration',
      description: '',
      sourceCustomerServerId: 91,
      targetCustomerServerId: 92,
      perchEnvironment: 'Development',
      sourceResources: [source()],
      mappings: [supplied],
    });
    expect(draft.pipelines[0].target).toEqual({
      mode: 'DEFINE',
      definition: {
        resource_name: 'Exports/Orders.CSV',
        resource_properties: { dataset: 'Finance_2026' },
      },
      strategy_id: 8,
    });
  });

  it('preserves exact S3 bucket and key prefix without connector-name logic', () => {
    const target = discovery([
      {
        key: 'bucket',
        display_name: 'Bucket',
        input_type: 'TEXT',
        required: true,
      },
    ]);
    const [initial] = reconcileDittoeResourceMappings(
      [],
      [source()],
      target,
      () => '40000000-0000-0000-0000-000000000004'
    );
    const mapping = complete(initial, { bucket: 'Case-Sensitive-Bucket' });
    const draft = buildDittoeWizardDraft({
      projectId: '20000000-0000-0000-0000-000000000002',
      name: 'S3 export',
      description: '',
      sourceCustomerServerId: 91,
      targetCustomerServerId: 92,
      perchEnvironment: 'Development',
      sourceResources: [source()],
      mappings: [mapping],
    });
    expect(draft.pipelines[0].target).toMatchObject({
      mode: 'DEFINE',
      definition: {
        resource_name: 'Exports/Orders.CSV',
        resource_properties: { bucket: 'Case-Sensitive-Bucket' },
      },
    });
  });

  it('makes existing versus define explicit and keeps qualified same-name resources independent', () => {
    const target = discovery(
      [
        {
          key: 'schema',
          display_name: 'Schema',
          input_type: 'TEXT',
          required: true,
        },
      ],
      [
        {
          reference: {
            customer_server_id: 92,
            resource_name: 'Orders',
            identity_properties: { schema: 'Sales' },
          },
          properties: { schema: 'Sales' },
        },
        {
          reference: {
            customer_server_id: 92,
            resource_name: 'Orders',
            identity_properties: { schema: 'sales' },
          },
          properties: { schema: 'sales' },
        },
      ]
    );
    const [ambiguous] = reconcileDittoeResourceMappings(
      [],
      [source()],
      target,
      () => '40000000-0000-0000-0000-000000000004'
    );
    expect(ambiguous.target).toEqual({ mode: 'UNSELECTED' });

    const exactOne = { ...target, resources: target.resources.slice(0, 1) };
    const [existing] = reconcileDittoeResourceMappings(
      [],
      [source()],
      exactOne,
      () => '40000000-0000-0000-0000-000000000004'
    );
    expect(existing.target).toMatchObject({
      mode: 'EXISTING',
      resourceReference: target.resources[0].reference,
    });
    const mappedExisting = {
      ...applyDiscoveredSourceFields(existing, ['OrderID']),
      fieldMappings: [
        { sourceFieldName: 'OrderID', targetFieldName: 'OrderID' },
      ],
    };
    const existingDraft = buildDittoeWizardDraft({
      projectId: '20000000-0000-0000-0000-000000000002',
      name: 'Existing target',
      description: '',
      sourceCustomerServerId: 91,
      targetCustomerServerId: 92,
      perchEnvironment: 'Development',
      sourceResources: [source()],
      mappings: [mappedExisting],
    });
    expect(existingDraft.pipelines[0].target).toEqual({
      mode: 'EXISTING',
      resource_reference: target.resources[0].reference,
      strategy_id: 8,
    });

    const [defined] = reconcileDittoeResourceMappings(
      [],
      [source('NewOrders')],
      target,
      () => '50000000-0000-0000-0000-000000000005'
    );
    expect(defined.target).toMatchObject({
      mode: 'DEFINE',
      resourceName: 'NewOrders',
    });
  });

  it('preserves explicit field subsets, mappings, renames, client ids, and user names', () => {
    const selected = source('Orders', ['OrderID']);
    const target = discovery([
      {
        key: 'schema',
        display_name: 'Schema',
        input_type: 'TEXT',
        required: true,
      },
    ]);
    const [initial] = reconcileDittoeResourceMappings(
      [],
      [selected],
      target,
      () => '40000000-0000-0000-0000-000000000004'
    );
    const edited = {
      ...applyDiscoveredSourceFields(initial, ['OrderID']),
      pipelineName: 'Orders chosen by user',
      target: {
        mode: 'DEFINE' as const,
        resourceName: 'OrderArchive',
        resourceProperties: { schema: 'Reporting' },
        strategyId: 8,
      },
      fieldMappings: [
        { sourceFieldName: 'OrderID', targetFieldName: 'OrderKey' },
      ],
    };
    const [reconciled] = reconcileDittoeResourceMappings(
      [edited],
      [selected],
      target,
      () => 'not-used'
    );
    expect(reconciled.clientEntryId).toBe(initial.clientEntryId);
    expect(reconciled.pipelineName).toBe('Orders chosen by user');

    const draft = buildDittoeWizardDraft({
      projectId: '20000000-0000-0000-0000-000000000002',
      name: 'User name',
      description: '',
      sourceCustomerServerId: 91,
      targetCustomerServerId: 92,
      perchEnvironment: 'Development',
      sourceResources: [selected] as Resource[],
      mappings: [reconciled],
    });
    expect(draft.pipelines[0]).toMatchObject({
      client_entry_id: '40000000-0000-0000-0000-000000000004',
      pipeline_name: 'Orders chosen by user',
      source: {
        field_selection: { mode: 'EXPLICIT', field_names: ['OrderID'] },
      },
      field_mappings: [
        { source_field_name: 'OrderID', target_field_name: 'OrderKey' },
      ],
    });
  });

  it('validates blank target names without changing exact quoted-column identity', () => {
    const target = discovery([
      {
        key: 'schema',
        display_name: 'Schema',
        input_type: 'TEXT',
        required: true,
      },
    ]);
    const [initial] = reconcileDittoeResourceMappings(
      [],
      [source()],
      target,
      () => '40000000-0000-0000-0000-000000000004'
    );
    const exactTargetName = ' OrderKey ';
    const mapping = {
      ...applyDiscoveredSourceFields(initial, ['OrderID', 'CustomerName']),
      target: {
        mode: 'DEFINE' as const,
        resourceName: 'OrdersArchive',
        resourceProperties: { schema: 'Reporting' },
        strategyId: 8,
      },
      fieldMappings: [
        { sourceFieldName: 'OrderID', targetFieldName: 'OrderKey' },
        { sourceFieldName: 'CustomerName', targetFieldName: exactTargetName },
      ],
    };

    expect(
      validateDittoeResourceMappings([mapping], [source()], target).valid
    ).toBe(true);
    const draft = buildDittoeWizardDraft({
      projectId: '20000000-0000-0000-0000-000000000002',
      name: 'Exact target',
      description: '',
      sourceCustomerServerId: 91,
      targetCustomerServerId: 92,
      perchEnvironment: 'Development',
      sourceResources: [source()],
      mappings: [mapping],
    });
    expect(draft.pipelines[0].field_mappings[1].target_field_name).toBe(
      exactTargetName
    );

    const exactDuplicate = {
      ...mapping,
      fieldMappings: mapping.fieldMappings.map((fieldMapping) => ({
        ...fieldMapping,
        targetFieldName: 'OrderKey',
      })),
    };
    expect(
      validateDittoeResourceMappings([exactDuplicate], [source()], target)
    ).toMatchObject({ valid: false });
  });
});

 it('permits unopened mappings before Save but requires complete mappings before submission', () => {
   const sources = [source()];
   const target = discovery([]);
   const mappings = reconcileDittoeResourceMappings([], sources, target);
   expect(validateDittoeResourceMappings(mappings, sources, target).valid).toBe(false);
   expect(validateDittoeResourceMappings(mappings, sources, target, { allowUnloadedFields: true }).valid).toBe(true);
   expect(validateDittoeResourceMappings([{ ...mappings[0], target: { mode: 'UNSELECTED' } }], sources, target,
     { allowUnloadedFields: true }).valid).toBe(false);
 });

 it('prepares unopened rows at Save, preserves custom mappings and explicit subsets', async () => {
   const sources = [source('Orders'), source('Customers', ['CustomerName'])];
   const target = discovery([]);
   const mappings = reconcileDittoeResourceMappings([], sources, target);
   mappings[0] = complete(mappings[0], {});
   const load = vi.fn(async (reference) => ({ contract_version: 1 as const, resource_reference: reference,
     fields: [{ name: 'OrderID', data_type: 'String', nullable: false }, { name: 'CustomerName', data_type: 'String', nullable: false }] }));
   const progress = vi.fn();
   const prepared = await prepareWizardMappings(mappings, sources, load, new AbortController().signal, progress);
   expect(load).toHaveBeenCalledTimes(1);
   expect(load).toHaveBeenCalledWith(sources[1].dittoe.reference);
   expect(prepared[0]).toBe(mappings[0]);
   expect(prepared[1].fieldMappings).toEqual([{ sourceFieldName: 'CustomerName', targetFieldName: 'CustomerName' }]);
   expect(progress).toHaveBeenCalledWith('Preparing field mappings 2 of 2: Customers', 1, 2);
   expect(validateDittoeResourceMappings(prepared, sources, target).valid).toBe(true);
 });

 it('stops preparation after cancellation and reports table-specific failures for retry', async () => {
   const sources = [source()];
   const mappings = reconcileDittoeResourceMappings([], sources, discovery([]));
   const controller = new AbortController();
   const load = vi.fn(async () => { controller.abort(); throw new Error('Cancelled'); });
   await expect(prepareWizardMappings(mappings, sources, load, controller.signal, () => {})).rejects.toMatchObject({ name: 'AbortError' });
   await expect(prepareWizardMappings(mappings, sources, async () => { throw new Error('Connection unavailable'); },
     new AbortController().signal, () => {})).rejects.toThrow('Orders Pipeline: Unable to prepare fields for Orders. Connection unavailable');
   expect(mappings[0].fieldMappings).toEqual([]);
 });

it('generates all automatic mappings on Save and rejects unavailable explicit columns', async () => {
  const target = discovery([]);
  const sources = [source()];
  const mappings = reconcileDittoeResourceMappings([], sources, target);
  const load = async () => ({ contract_version: 1 as const, resource_reference: sources[0].dittoe.reference,
    fields: [{ name: 'OrderID', data_type: 'String', nullable: false }] });
  const prepared = await prepareWizardMappings(mappings, sources, load, new AbortController().signal, () => {});
  expect(prepared[0].fieldMappings).toEqual([{ sourceFieldName: 'OrderID', targetFieldName: 'OrderID' }]);
  expect(validateDittoeResourceMappings(prepared, sources, target).valid).toBe(true);
  await expect(prepareWizardMappings(mappings, [source('Orders', ['RemovedColumn'])], load,
    new AbortController().signal, () => {})).rejects.toThrow('Selected source fields are missing');
});


it('uses connector rules equally for expanded fields and unopened Save mappings', async () => {
  const sources = [source('Employment')];
  const target = discovery([]);
  const rules = { allowed_character_pattern: '[a-zA-Z_-]' };
  target.target_definition!.field_name_rules = rules;
  const mappings = reconcileDittoeResourceMappings([], sources, target);
  const names = ['Emp.StartDate', 'Name.Prefix'];
  const opened = applyDiscoveredSourceFields(mappings[0], names, rules);
  const prepared = await prepareWizardMappings(mappings, sources, async () => ({
    contract_version: 1, resource_reference: sources[0].dittoe.reference,
    fields: names.map(name => ({ name, data_type: 'String', nullable: true })),
  }), new AbortController().signal, () => {}, rules);
  expect(prepared[0]).toEqual(opened);
  expect(opened.fieldMappings).toEqual([
    { sourceFieldName: 'Emp.StartDate', targetFieldName: 'Emp-StartDate' },
    { sourceFieldName: 'Name.Prefix', targetFieldName: 'Name-Prefix' },
  ]);
  const edited = { ...opened, fieldMappings: [{ sourceFieldName: names[0], targetFieldName: 'ManualName' }] };
  expect(applyDiscoveredSourceFields(edited, names, rules).fieldMappings[0].targetFieldName).toBe('ManualName');
  const invalid = { ...opened, fieldMappings: [{ sourceFieldName: names[0], targetFieldName: names[0] }, opened.fieldMappings[1]] };
  expect(validateDittoeResourceMappings([invalid], sources, target).valid).toBe(false);
});

it('preserves existing field identity and rejects substitution collisions', () => {
  const sources = [source()];
  const target = discovery([], [{ reference: { customer_server_id: 92, resource_name: 'Orders', identity_properties: { schema: 'Sales' } }, properties: { schema: 'Sales' } }]);
  const rules = { allowed_character_pattern: '[a-zA-Z_-]' };
  const existing = reconcileDittoeResourceMappings([], sources, target)[0];
  expect(existing.target.mode).toBe('EXISTING');
  expect(applyDiscoveredSourceFields(existing, ['Emp.StartDate'], rules).fieldMappings[0].targetFieldName).toBe('Emp.StartDate');
  const defineTarget = discovery([]);
  defineTarget.target_definition!.field_name_rules = rules;
  const mapping = reconcileDittoeResourceMappings([], sources, defineTarget)[0];
  const collision = applyDiscoveredSourceFields(mapping, ['a.b', 'a-b'], rules);
  expect(validateDittoeResourceMappings([collision], sources, defineTarget).message).toContain('must be unique');
});

it('maps unopened existing targets only to discovered identities using connector suggestions', async () => {
  const sources = [source('Orders')];
  const target = discovery([], [{ reference: { customer_server_id: 92, resource_name: 'Orders', identity_properties: { schema: 'Sales' } }, properties: { schema: 'Sales' } }]);
  const rules = { allowed_character_pattern: '[a-zA-Z_-]' };
  const mapping = reconcileDittoeResourceMappings([], sources, target)[0];
  const response = (names: string[]) => ({ contract_version: 1 as const, resource_reference: sources[0].dittoe.reference,
    fields: names.map(name => ({ name, data_type: 'String', nullable: true })) });
  const loadSource = vi.fn(async () => response(['Emp.StartDate']));
  const loadTarget = vi.fn(async () => response(['Emp-StartDate']));
  const prepared = await prepareWizardMappings([mapping], sources, loadSource,
    new AbortController().signal, () => {}, rules, loadTarget);
  expect(prepared[0].fieldMappings).toEqual([{ sourceFieldName: 'Emp.StartDate', targetFieldName: 'Emp-StartDate' }]);
  expect(loadTarget).toHaveBeenCalledWith(mapping.target.mode === 'EXISTING' ? mapping.target.resourceReference : undefined);
  expect(prepared[0]).toEqual(applyDiscoveredSourceFields(mapping, ['Emp.StartDate'], rules, ['Emp-StartDate']));
  expect(applyDiscoveredSourceFields(mapping, ['Emp.StartDate'], rules, ['Emp.StartDate', 'Emp-StartDate']).fieldMappings[0].targetFieldName).toBe('Emp.StartDate');

  const opened = applyDiscoveredSourceFields(mapping, ['Emp.StartDate'], rules);
  loadSource.mockClear();
  const reopened = await prepareWizardMappings([opened], sources, loadSource,
    new AbortController().signal, () => {}, rules, loadTarget);
  expect(reopened[0].fieldMappings).toEqual(prepared[0].fieldMappings);
  expect(loadSource).not.toHaveBeenCalled();
  const manual = { ...opened, fieldMappings: [{ sourceFieldName: 'Emp.StartDate', targetFieldName: 'ChosenDate' }] };
  const manualResult = await prepareWizardMappings([manual], sources, loadSource,
    new AbortController().signal, () => {}, rules, async () => response(['ChosenDate']));
  expect(manualResult[0].fieldMappings).toEqual(manual.fieldMappings);
  await expect(prepareWizardMappings([manual], sources, loadSource,
    new AbortController().signal, () => {}, rules, loadTarget)).rejects.toThrow('ChosenDate was not found');
  await expect(prepareWizardMappings([mapping], sources, async () => response(['a.b', 'a-b']),
    new AbortController().signal, () => {}, rules, async () => response(['a-b']))).rejects.toThrow('one-to-one');
  await expect(prepareWizardMappings([mapping], sources, loadSource,
    new AbortController().signal, () => {}, rules, async () => response(['OtherField']))).rejects.toThrow('Emp.StartDate was not found');
  const controller = new AbortController();
  await expect(prepareWizardMappings([mapping], sources, loadSource, controller.signal, () => {}, rules,
    async () => { controller.abort(); return response(['Emp-StartDate']); })).rejects.toMatchObject({ name: 'AbortError' });
});
