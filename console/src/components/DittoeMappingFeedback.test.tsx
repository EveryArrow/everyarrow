// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { renderToStaticMarkup } from 'react-dom/server';
import { expect, it, vi } from 'vitest';
import DittoeResourceMapping from './DittoeResourceMapping';
import OrchestrationProgressView from './OrchestrationProgressView';
import TargetCreationSettings from './TargetCreationSettings';
import DittoeReviewFeedback from './DittoeReviewFeedback';
import { parseDittoeResourceDiscovery } from '../dittoe/discoveryContract';
import { applyDiscoveredSourceFields, inheritSharedTargetSettings, reconcileDittoeResourceMappings, validateDittoeResourceMappings } from '../dittoe/targetMapping';
import type { DittoeWizardResource } from '../dittoe/wizardDraft';

const fieldHook = vi.hoisted(() => vi.fn< (project?: string, role?: string, reference?: unknown) => { data: undefined; error: undefined } >(() => ({ data: undefined, error: undefined })));
vi.mock('../hooks/useDittoeResourceDiscovery', () => ({ useDittoeResourceFields: fieldHook }));

const discovery = (key: string, inputType: 'TEXT' | 'SELECT') => parseDittoeResourceDiscovery({
  contract_version: 1,
  connection: { customer_server_id: 2, supported_server_id: 2, name: 'Target', fads_type: 'Database' },
  role: 'TARGET',
  capabilities: { resource_catalog: true, resource_fields: true, resource_presentation: true,
    orchestration_metadata: false, resource_dependencies: false, merge_properties: false, new_target_definition: true },
  presentation: { resource_name_label: 'Table', resource_properties: [], identity_property_keys: [key] },
  strategy: { default_id: 1, options: [{ id: 1, name: 'Insert' }] },
  target_definition: { resource_name_label: 'Table', required_properties: [
    { key, display_name: key, input_type: inputType, required: true, ...(inputType === 'SELECT' ? { options: ['empty_dataset'] } : {}) },
  ] }, resources: [],
});

it('renders dataset choices without target tables and explains empty choices', () => {
  const target = discovery('dataset', 'SELECT');
  const render = () => renderToStaticMarkup(<DittoeResourceMapping projectId="project" sourceResources={[]}
    targetDiscovery={target} targetDiscoveryError={undefined} targetDiscoveryLoading={false}
    previewError={undefined} mappings={[]} onMappingsChange={() => {}} />);
  expect(render()).toContain('<select');
  expect(render()).toContain('value="empty_dataset"');
  expect(render()).not.toContain('<input aria-label="Dataset"');
  target.target_definition!.required_properties[0].options = [];
  expect(render()).toContain('No dataset choices were returned');
  expect(render()).not.toContain('<input aria-label="Dataset"');
});

it('renders creation from arbitrary connector metadata rather than provider names', () => {
  const target = discovery('namespace', 'SELECT');
  target.target_definition!.creation = { policy_property: 'createNamespace', resource_property: 'namespace',
    required_properties: [{ key: 'region', display_name: 'Region', input_type: 'TEXT', required: true }] };
  const markup = renderToStaticMarkup(<TargetCreationSettings discovery={target} sources={[]} mappings={[]}
    onChange={() => {}} />);
  expect(markup).toContain('Create if missing');
  expect(markup).toContain('Target namespace');
  expect(markup).not.toContain('BigQuery');
});

it('persists opt-in creation intent and reveals connector-required settings', async () => {
  const target = discovery('namespace', 'SELECT');
  target.target_definition!.creation = { policy_property: 'createNamespace', resource_property: 'namespace',
    required_properties: [{ key: 'region', display_name: 'Region', input_type: 'TEXT', required: true }] };
  const source = { resourceName: 'Orders', dittoe: { key: 'orders',
    reference: { customer_server_id: 1, resource_name: 'Orders', identity_properties: {} },
    fieldSelection: { mode: 'ALL', fieldNames: [] }, strategyId: 1 } } as unknown as DittoeWizardResource;
  let mappings = reconcileDittoeResourceMappings([], [source], target, () => 'entry');
  const host = document.createElement('div');
  const root = createRoot(host);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const render = () => root.render(<TargetCreationSettings discovery={target} sources={[source]}
    mappings={mappings} onChange={next => { mappings = next; }} />);
  try {
    await act(async () => render());
    await act(async () => host.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click());
    expect(mappings[0].target).toMatchObject({ mode: 'DEFINE', resourceProperties: { createNamespace: 'true' } });
    await act(async () => render());
    expect(host.querySelector('input[aria-label="Region"]')).not.toBeNull();
    expect(host.querySelector('input[aria-label="namespace"]')).not.toBeNull();
  } finally {
    await act(async () => root.unmount());
    vi.unstubAllGlobals();
  }
});

it('shows the missing-schema reason and navigates to its table', async () => {
  const target = discovery('schema', 'TEXT');
  const source = { resourceName: 'Orders', dittoe: { key: 'orders',
    reference: { customer_server_id: 1, resource_name: 'Orders', identity_properties: {} },
    fieldSelection: { mode: 'ALL', fieldNames: [] }, strategyId: 1 } } as unknown as DittoeWizardResource;
  const mappings = reconcileDittoeResourceMappings([], [source], target, () => 'entry').map(
    (mapping) => applyDiscoveredSourceFields(mapping, ['id']));
  const host = document.createElement('div');
  const row = document.createElement('section');
  row.id = 'dittoe-mapping-entry';
  row.tabIndex = -1;
  row.innerHTML = '<details><summary>Fields</summary></details>';
  row.scrollIntoView = vi.fn();
  document.body.append(host, row);
  const root = createRoot(host);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  try {
    await act(async () => root.render(<DittoeReviewFeedback mappings={mappings} sources={[source]}
      discovery={target} loading={false} error={undefined} />));
    expect(host.textContent).toContain('Orders Pipeline: schema is required.');
    await act(async () => host.querySelector('button')!.click());
    expect(row.scrollIntoView).toHaveBeenCalled();
    expect(row.querySelector('details')!.open).toBe(true);
    expect(document.activeElement).toBe(row);
  } finally {
    await act(async () => root.unmount());
    host.remove(); row.remove(); vi.unstubAllGlobals();
  }
});

const sourceResource = (name: string) => ({ resourceName: name, dittoe: { key: name,
  reference: { customer_server_id: 1, resource_name: name, identity_properties: {} },
  fieldSelection: { mode: 'ALL', fieldNames: [] }, strategyId: 1 } }) as unknown as DittoeWizardResource;

it('shows mixed shared values and applies the selected namespace to every row', async () => {
  const target = discovery('namespace', 'SELECT');
  target.target_definition!.creation = { policy_property: 'createNamespace', resource_property: 'namespace', required_properties: [] };
  const sources = [sourceResource('Orders'), sourceResource('Customers')];
  let mappings = reconcileDittoeResourceMappings([], sources, target);
  mappings[0].target = { mode: 'DEFINE', resourceName: 'Orders', resourceProperties: { namespace: 'empty_dataset' }, strategyId: 1 };
  const host = document.createElement('div'); const root = createRoot(host);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  try {
    const render = () => root.render(<TargetCreationSettings discovery={target} sources={sources} mappings={mappings}
      onChange={next => { mappings = next; }} />);
    await act(async () => render());
    const select = host.querySelector('select')!;
    expect(select.value).toBe('');
    expect(select.selectedOptions[0].textContent).toContain('Mixed values');
    await act(async () => { select.value = 'empty_dataset'; select.dispatchEvent(new Event('change', { bubbles: true })); });
    expect(mappings.every(({ target }) => target.mode === 'DEFINE' && target.resourceProperties.namespace === 'empty_dataset')).toBe(true);
    await act(async () => render());
    expect(host.querySelector('select')!.value).toBe('empty_dataset');
  } finally { await act(async () => root.unmount()); vi.unstubAllGlobals(); }
});

it('renders a selectable grid and changes strategy only for selected rows', async () => {
  const target = discovery('namespace', 'TEXT');
  target.strategy.options.push({ id: 2, name: 'Replace' });
  const sources = [sourceResource('Orders'), sourceResource('Customers')];
  let mappings = reconcileDittoeResourceMappings([], sources, target);
  const host = document.createElement('div'); const root = createRoot(host);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  try {
    const render = () => root.render(<DittoeResourceMapping projectId="project" sourceResources={sources}
      targetDiscovery={target} targetDiscoveryError={undefined} targetDiscoveryLoading={false} previewError={undefined}
      mappings={mappings} onMappingsChange={next => { mappings = next; }} />);
    await act(async () => render());
    expect(host.querySelectorAll('tbody tr')).toHaveLength(2);
    expect(host.querySelector('details')!.open).toBe(false);
    const bulk = host.querySelector<HTMLSelectElement>('[aria-label="Write strategy for selected rows"]')!;
    expect(bulk.disabled).toBe(true);
    await act(async () => host.querySelector<HTMLInputElement>('[aria-label="Select Orders"]')!.click());
    expect(bulk.disabled).toBe(false);
    await act(async () => { bulk.value = '2'; bulk.dispatchEvent(new Event('change', { bubbles: true })); });
    expect(mappings[0].target).toMatchObject({ strategyId: 2 });
    expect(mappings[1].target).toMatchObject({ strategyId: 1 });
    await act(async () => render());
    await act(async () => host.querySelector<HTMLInputElement>('[aria-label="Select all rows"]')!.click());
    await act(async () => { bulk.value = '2'; bulk.dispatchEvent(new Event('change', { bubbles: true })); });
    expect(mappings.every(({ target }) => target.mode !== 'UNSELECTED' && target.strategyId === 2)).toBe(true);
  } finally { await act(async () => root.unmount()); vi.unstubAllGlobals(); }
});

it('shows the shared orchestration progress view during discovery', () => {
  const markup = renderToStaticMarkup(<DittoeResourceMapping projectId="project" sourceResources={[]}
    targetDiscovery={undefined} targetDiscoveryError={undefined} targetDiscoveryLoading previewError={undefined}
    mappings={[]} onMappingsChange={() => {}} />);
  expect(markup).toContain(renderToStaticMarkup(
    <OrchestrationProgressView title="Loading target resources"
      message="Reading the target connection's resource catalog. Large catalogs can take longer." />
  ));
  expect(markup).not.toContain('<progress');
  expect(markup).toContain('role="status"');
});

it('shows reported catalog activity count and elapsed time without a fake percentage', () => {
  const markup = renderToStaticMarkup(<DittoeResourceMapping projectId="project" sourceResources={[]}
    targetDiscovery={undefined} targetDiscoveryError={undefined} targetDiscoveryLoading previewError={undefined}
    targetDiscoveryProgress={{ message: 'Reading table metadata: sales.Orders', discoveredCount: 12, elapsedSeconds: 37 }}
    mappings={[]} onMappingsChange={() => {}} />);
  expect(markup).toContain('Reading table metadata: sales.Orders');
  expect(markup).toContain('12 resources discovered');
  expect(markup).toContain('37s elapsed');
  expect(markup).not.toContain('aria-valuenow');
  expect(markup).not.toContain('0%');
});

it('keeps creation settings when adding source rows and permits save after selecting the shared location', () => {
  const target = discovery('dataset', 'SELECT');
  target.target_definition!.creation = { policy_property: 'createDataset', resource_property: 'dataset',
    required_properties: [{ key: 'region', display_name: 'Region', input_type: 'TEXT', required: true }] };
  const sources = [sourceResource('Orders'), sourceResource('Customers')];
  const previous = reconcileDittoeResourceMappings([], sources.slice(0, 1), target);
  previous[0].target = { mode: 'DEFINE', resourceName: 'Orders', strategyId: 1,
    resourceProperties: { dataset: 'new_dataset', createDataset: 'true', region: 'US' } };
  const next = inheritSharedTargetSettings(previous, reconcileDittoeResourceMappings(previous, sources, target), sources, target)
    .map(mapping => applyDiscoveredSourceFields(mapping, ['id']));
  expect(next[1].target).toMatchObject({ mode: 'DEFINE', resourceProperties: { dataset: 'new_dataset', createDataset: 'true', region: 'US' } });
  expect(validateDittoeResourceMappings(next, sources, target)).toMatchObject({ valid: true });
});

it('requests fields only for an expanded mapping row', async () => {
  const target = discovery('schema', 'TEXT');
  const sources = ['Orders', 'Customers'].map(name => ({ resourceName: name, dittoe: { key: name,
    reference: { customer_server_id: 1, resource_name: name, identity_properties: {} },
    fieldSelection: { mode: 'ALL', fieldNames: [] }, strategyId: 1 } }) as unknown as DittoeWizardResource);
  const mappings = reconcileDittoeResourceMappings([], sources, target);
  const host = document.createElement('div');
  const root = createRoot(host);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  fieldHook.mockClear();
  try {
    await act(async () => root.render(<DittoeResourceMapping projectId="project" sourceResources={sources}
      targetDiscovery={target} targetDiscoveryLoading={false} targetDiscoveryError={undefined}
      previewError={undefined} mappings={mappings} onMappingsChange={() => {}} />));
    expect(fieldHook.mock.calls.every(args => args[2] === undefined)).toBe(true);
    fieldHook.mockClear();
    await act(async () => {
      const details = host.querySelector('details')!;
      details.open = true;
      details.dispatchEvent(new Event('toggle'));
    });
    expect(fieldHook.mock.calls.some(args => args[2] === sources[0].dittoe.reference)).toBe(true);
    expect(fieldHook.mock.calls.some(args => args[2] === sources[1].dittoe.reference)).toBe(false);
  } finally {
    await act(async () => root.unmount());
    vi.unstubAllGlobals();
  }
});

it('offers only an existing dataset and defines missing tables without creation settings', async () => {
  const target = discovery('dataset', 'SELECT');
  const sources = [sourceResource('NewTable')];
  let mappings = reconcileDittoeResourceMappings([], sources, target);
  mappings[0].target = { mode: 'DEFINE', resourceName: 'NewTable', strategyId: 1,
    resourceProperties: { dataset: 'old_dataset', createDatasetIfMissing: 'true', datasetLocation: 'US' } };
  const host = document.createElement('div'); const root = createRoot(host);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  try {
    const render = () => root.render(<DittoeResourceMapping projectId="project" sourceResources={sources}
      targetDiscovery={target} targetDiscoveryLoading={false} targetDiscoveryError={undefined} previewError={undefined}
      mappings={mappings} onMappingsChange={next => { mappings = next; }} />);
    await act(async () => render());
    expect(host.textContent).not.toContain('Create if missing');
    expect(host.textContent).not.toContain('Create new Dataset');
    expect(host.querySelector('[aria-label="Dataset location"]')).toBeNull();
    expect(host.querySelector('input[aria-label="Dataset"]')).toBeNull();
    const select = host.querySelector<HTMLSelectElement>('select[aria-label="Dataset"]')!;
    await act(async () => { select.value = 'empty_dataset'; select.dispatchEvent(new Event('change', { bubbles: true })); });
    expect(mappings[0].target).toEqual({ mode: 'DEFINE', resourceName: 'NewTable', strategyId: 1,
      resourceProperties: { dataset: 'empty_dataset' } });
    expect(validateDittoeResourceMappings(mappings, sources, target, { allowUnloadedFields: true }).valid).toBe(true);
  } finally { await act(async () => root.unmount()); vi.unstubAllGlobals(); }
});
