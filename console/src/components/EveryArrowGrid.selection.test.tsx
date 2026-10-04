// @vitest-environment jsdom
import { useState } from 'react';
import { act } from 'react-dom/test-utils';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { EveryArrowGrid } from './EveryArrowGrid';
import FoundryServerResources from './FoundryServerResources';
import type { FunctionType } from './TemplatePages/everyarrow/Foundry/functionTypes';
import type { Resource } from '../models/everyarrow/Resource';
import type { SupportedServer } from '../models/everyarrow/SupportedServer';

vi.mock('../hooks/useFoundryConsole', () => ({
  useFoundryServerResources: () => ({
    data: resources,
  }),
  useFoundryResourceFields: () => ({}),
}));
vi.mock('../hooks/useServerStrategies', () => ({
  default: () => ({ data: strategies }),
}));
vi.mock('../utils', () => ({ buildServer: () => ({}) }));
const strategies: never[] = [];
const server: SupportedServer = {
  id: 1,
  name: 'PostgreSQL',
  type: 'Database',
  icon: '',
  properties: [],
};
const resources = [3, 1, 2].map((id) => ({
  resourceID: id,
  resourceName: `Table${id}`,
  resourceProperties: { schema: id === 3 ? 'a' : 'b' },
  fields: [],
  strategy: '',
  server: {
    id: 1,
    name: 'Test',
    type: 'Database',
    connectionDetails: {},
    additionalProperties: null,
  },
  serverType: 'Database',
})) as Resource[];
const functionConfig = {
  globalFunctions: [],
  tableFunctionOverrides: {},
  onTableFunctionsChange: () => {},
};
let unavailableTables: Record<string, string> = {};
function FoundryHarness() {
  const [overrides, setOverrides] = useState<Record<string, FunctionType[]>>({});
  const [selected, setSelected] = useState<Resource[]>([]);
  return (
    <>
      <output>{selected.map((row) => row.resourceID).join(',')}</output>
      <FoundryServerResources
        serverName="Test"
        supportedServer={server}
        serverConnectionDetails={{}}
        serverResources={selected}
        updateServerResources={setSelected}
        resourceType="source"
        functionConfig={{ ...functionConfig, tableFunctionOverrides: overrides, onTableFunctionsChange: (key, functions) => setOverrides(current => ({ ...current, [key]: functions })) }}
        unavailableTables={unavailableTables}
      />
    </>
  );
}

const rows = [
  { id: 1, name: 'One' },
  { id: 2, name: 'Two' },
];
const columns = [{ field: 'name' as const, title: 'Table' }];
const getRowId = (row: (typeof rows)[number]) => row.id;
function Harness() {
  const [selected, setSelected] = useState<typeof rows>([]);
  return (
    <>
      <output>{selected.map((row) => row.id).join(',')}</output>
      <EveryArrowGrid
        ariaLabel="Test selection"
        data={rows}
        columns={columns}
        getRowId={getRowId}
        selection="multiple"
        showSelectionColumn
        pagination={false}
        selectedRowIds={selected.map((row) => row.id)}
        onSelectionChange={setSelected}
      />
    </>
  );
}
let host: HTMLDivElement;
let root: Root;
beforeEach(() => {
  unavailableTables = {};
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    }
  );
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(900);
  vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockReturnValue(300);
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function mount(foundry = false) {
  await act(async () => {
    root.render(foundry ? <FoundryHarness /> : <Harness />);
  });
  await vi.waitFor(() =>
    expect(host.querySelector('.tabulator-row input')).not.toBeNull()
  );
}
it('publishes a checked row to the parent selection', async () => {
  await mount();
  await act(async () =>
    (host.querySelector('.tabulator-row input') as HTMLInputElement).click()
  );
  expect(host.querySelector('output')?.textContent).toBe('1');
});
it('keeps the Foundry single selection available to the wizard', async () => {
  await mount(true);
  await act(async () =>
    (host.querySelector('.tabulator-row input') as HTMLInputElement).click()
  );
  await vi.waitFor(() =>
    expect(host.querySelector('output')?.textContent).toBe('3')
  );
});
it('keeps the Foundry header selection available to the wizard', async () => {
  await mount(true);
  await act(async () =>
    (host.querySelector('.tabulator-header input') as HTMLInputElement).click()
  );
  await vi.waitFor(() =>
    expect(host.querySelector('output')?.textContent).toBe('3,1,2')
  );
});
it('publishes all rows when the header checkbox is checked', async () => {
  await mount();
  await act(async () =>
    (host.querySelector('.tabulator-header input') as HTMLInputElement).click()
  );
  expect(host.querySelector('output')?.textContent).toBe('1,2');
});
it('selects every available table from a partial selection', async () => {
  await mount(true);
  await act(async () =>
    (host.querySelector('.tabulator-row input') as HTMLInputElement).click()
  );
  expect(host.querySelector('output')?.textContent).toBe('3');
  await act(async () =>
    (host.querySelector('.tabulator-header input') as HTMLInputElement).click()
  );
  expect(host.querySelector('output')?.textContent).toBe('3,1,2');
  expect(
    (host.querySelector('.tabulator-header input') as HTMLInputElement).checked
  ).toBe(true);
  await act(async () =>
    (host.querySelector('.tabulator-header input') as HTMLInputElement).click()
  );
  expect(host.querySelector('output')?.textContent).toBe('');
});
it('bulk-selects only available tables', async () => {
  unavailableTables = { 'b.Table1': 'Existing surface' };
  await mount(true);
  await act(async () =>
    (host.querySelector('.tabulator-header input') as HTMLInputElement).click()
  );
  expect(host.querySelector('output')?.textContent).toBe('3,2');
});
it('orders schema ascending before table ascending', async () => {
  await mount(true);
  const names = Array.from(
    host.querySelectorAll('.tabulator-row [tabulator-field="resourceName"]')
  ).map((cell) => cell.textContent);
  expect(names).toEqual(['Table3', 'Table1', 'Table2']);
});

it('Shift-selects a contiguous schema in displayed order', async () => {
  await mount(true);
  const checkboxes=host.querySelectorAll<HTMLInputElement>('.tabulator-row input[aria-label="Select Row"]');
  await act(async () => checkboxes[1]!.click());
  await act(async () => checkboxes[2]!.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,shiftKey:true})));
  expect(host.querySelector('output')?.textContent).toBe('1,2');
  expect(checkboxes[0]!.checked).toBe(false);
  expect(checkboxes[2]!.checked).toBe(true);
});
it('Shift-selects backwards and excludes unavailable tables', async () => {
  unavailableTables = { 'b.Table1':'Existing surface' };
  await mount(true);
  const checkboxes=host.querySelectorAll<HTMLInputElement>('.tabulator-row input[aria-label="Select Row"]');
  await act(async () => checkboxes[1]!.click());
  await act(async () => checkboxes[0]!.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,shiftKey:true})));
  expect(host.querySelector('output')?.textContent).toBe('3,2');
  expect(checkboxes[2]!.checked).toBe(false);
});
it('keeps expanded function controls and scroll position while changing write modes', async () => {
  vi.spyOn(HTMLElement.prototype,'offsetParent','get').mockImplementation(function(this:HTMLElement) {return this === document.body ? null : document.body;});
  await mount(true);
  await act(async () => (host.querySelector('.everyarrow-grid-detail-toggle') as HTMLButtonElement).click());
  await vi.waitFor(() => expect(host.querySelector('.everyarrow-grid-detail')).not.toBeNull());
  const detail=host.querySelector('.everyarrow-grid-detail')!;
  const switches=detail.querySelectorAll<HTMLInputElement>('input[role="switch"]');
  const upsert=switches[0]!;
  const insertUpdate=switches[1]!;
  expect(upsert).toBeDefined();
  expect(insertUpdate).toBeDefined();
  const holder=host.querySelector<HTMLElement>('.tabulator-tableholder')!;
  holder.scrollTop=150;
  upsert.focus();
  await act(async () => upsert.click());
  expect(host.querySelector('.everyarrow-grid-detail')).toBe(detail);
  expect(detail.querySelector('input[role="switch"]')).toBe(upsert);
  await vi.waitFor(() => expect(upsert.checked).toBe(true));
  expect(insertUpdate.checked).toBe(false);
  expect(detail.querySelector('[role="status"]')?.textContent).toContain('Insert and Update disabled');
  expect(holder.scrollTop).toBe(150);
  expect(document.activeElement).toBe(upsert);
  insertUpdate.focus();
  await act(async () => insertUpdate.click());
  expect(host.querySelector('.everyarrow-grid-detail')).toBe(detail);
  expect(detail.querySelectorAll('input[role="switch"]')[1]).toBe(insertUpdate);
  await vi.waitFor(() => expect(insertUpdate.checked).toBe(true));
  expect(upsert.checked).toBe(false);
  expect(detail.querySelector('[role="status"]')?.textContent).toContain('Upsert disabled');
  expect(holder.scrollTop).toBe(150);
  expect(document.activeElement).toBe(insertUpdate);
});

it('keeps ordinary checkboxes independently toggleable', async () => {
  await mount();
  const checkboxes=host.querySelectorAll<HTMLInputElement>('.tabulator-row input[aria-label="Select Row"]');
  await act(async () => checkboxes[0]!.click());
  await act(async () => checkboxes[1]!.click());
  expect(host.querySelector('output')?.textContent).toBe('1,2');
  await act(async () => checkboxes[1]!.click());
  expect(host.querySelector('output')?.textContent).toBe('1');
});
it('disables owned table checkboxes instead of showing rejected selections', async () => {
  unavailableTables = { 'b.Table1': 'Existing surface' };
  await mount(true);
  const names = Array.from(host.querySelectorAll('.tabulator-row [tabulator-field="resourceName"]')).map(cell => cell.textContent);
  expect(names).toEqual(['Table3', 'Table2', 'Table1Assigned to Existing surface']);
  const checkboxes = host.querySelectorAll<HTMLInputElement>('.tabulator-row input[aria-label="Select Row"]');
  expect(checkboxes[2]!.disabled).toBe(true);
  await act(async () => checkboxes[2]!.click());
  expect(checkboxes[2]!.checked).toBe(false);
  expect(host.querySelector('output')?.textContent).toBe('');
  await act(async () => checkboxes[0]!.click());
  await act(async () => checkboxes[1]!.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, shiftKey: true })));
  expect(host.querySelector('output')?.textContent).toBe('3,2');
});
