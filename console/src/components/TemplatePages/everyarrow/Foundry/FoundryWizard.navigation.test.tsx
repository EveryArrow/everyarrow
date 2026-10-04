// @vitest-environment jsdom
import { act, type ComponentProps } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import type SelectServer from '../../../SelectServer';
import type ServerResources from '../../../FoundryServerResources';
import Foundry from './index';
import { createFoundryProject, generateFoundryApi } from '../../../../hooks/useFoundryConsole';

vi.mock('../../../../hooks/useBackend', () => ({ default: vi.fn(), useBackend: vi.fn() }));
vi.mock('../../../../utils/keycloak-auth', () => ({ default: {} }));
vi.mock('../../../../hooks/useFoundryConsole', async importOriginal => ({
  ...await importOriginal<typeof import('../../../../hooks/useFoundryConsole')>(),
  useFoundryProjects: () => ({ data: [], isLoading: false }),
  useFoundryProjectEndpoint: () => ({ data: undefined, isLoading: false }),
  createFoundryProject: vi.fn(),
  generateFoundryApi: vi.fn(),
}));
vi.mock('../../../../projects/useProjects', () => ({ useProject: () => ({ data: { name: 'Demo' } }) }));
vi.mock('../../../../hooks/useModelsConsole', () => ({ useModels: () => ({ data: [] }) }));
vi.mock('./FoundryToolbarBindings', () => ({ FoundryToolbarBindings: () => null }));
vi.mock('../../../CircularProgressGauge', () => ({ default: () => <div data-testid="generation-gauge" /> }));
vi.mock('../../../SelectServer', () => ({
  default: (props: ComponentProps<typeof SelectServer>) => <button onClick={() => {
    props.updateSupportedServer({ name: 'PostgreSQL', type: 'Database' } as Parameters<typeof props.updateSupportedServer>[0]);
    props.updateServerId(1);
    props.updateServerName('AdventureWorks');
    props.updateUsingExistingServer(true);
  }}>Choose connection</button>,
}));
vi.mock('../../../FoundryServerResources', async importOriginal => ({
  ...await importOriginal<typeof import('../../../FoundryServerResources')>(),
  ResourceFunctionDetail: (props: ComponentProps<typeof import('../../../FoundryServerResources').ResourceFunctionDetail>) => <>
    <button onClick={() => props.functionConfig.onTableFunctionsChange('sales.customer', ['upsert', 'hard_delete', 'select_all'])}>Choose service plan</button>
    <button onClick={() => props.functionConfig.onTableFunctionsChange('sales.customer', ['delete'])}>Choose incomplete soft delete</button>
    <button onClick={() => props.functionConfig.onTableFunctionsChange('sales.customer', [])}>Clear services</button>
  </>,
  default: (props: ComponentProps<typeof ServerResources>) => <label>
    Select customer
    <input type="checkbox" checked={props.serverResources.length > 0} onChange={event => props.updateServerResources(event.target.checked ? [{
      resourceID: 1, resourceName: 'customer', resourceProperties: { schema: 'sales', table: 'customer', constraintMetadata: 'jdbc', primaryKeys: 'id', foreignKeys: '', databaseOwnedColumns: generatedKeys ? 'id' : '' }, fields: [],
      server: { id: 1, name: 'AdventureWorks', type: 'Database', connectionDetails: {}, additionalProperties: null },
      serverType: 'Database', strategy: '',
    }] : [])} />
  </label>,
}));

let generatedKeys = false;
let root: Root;
let host: HTMLDivElement;
beforeEach(() => { generatedKeys = false; vi.clearAllMocks(); vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true); });
afterEach(async () => { await act(async () => root?.unmount()); host?.remove(); vi.unstubAllGlobals(); });
async function click(label: string) {
  const button = [...host.querySelectorAll('button')].find(item => item.textContent?.trim() === label);
  expect(button).toBeDefined();
  await act(async () => button!.click());
}
async function start(withEnter = false) {
  const router = createMemoryRouter([{ path: '/foundry', element: <Foundry /> }], {
    initialEntries: ['/foundry?view=new&project_id=94c7147b-43e0-4326-a027-72094a66503f'],
  });
  host = document.createElement('div'); document.body.append(host); root = createRoot(host);
  await act(async () => root.render(<RouterProvider router={router} />));
  const name = host.querySelector<HTMLInputElement>('input[placeholder="API surface name"]')!;
  expect(document.activeElement).toBe(name);
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(name, 'Sales demo');
    name.dispatchEvent(new Event('input', { bubbles: true }));
  });
  if (withEnter) {
    await act(async () => { name.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true })); });
    expect(new URLSearchParams(router.state.location.search).get('step')).toBe('1');
  } else {
    await click('Next');
  }
  await click('Choose connection'); await click('Next');
  await act(async () => host.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click());
  await click('Next');
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('3');
  return router;
}
function expectDraft() {
  expect(host.querySelector<HTMLInputElement>('input[placeholder="API surface name"]')!.value).toBe('Sales demo');
  expect(host.querySelector<HTMLInputElement>('input[type="checkbox"]')!.checked).toBe(true);
}
it('focuses the surface name on opening and advances the first page with Enter', async () => {
  await start(true);
  expectDraft();
});
it('Enter advances Next but does not auto-generate or override focused controls', async () => {
  const router = await start();
  await click('Previous');
  const press = async (target: Element, options: KeyboardEventInit = {}) => {
    await act(async () => { target.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true, ...options })); });
  };
  const wizard = host.querySelector('[data-foundry-wizard]')!;
  await press(host.querySelector('input[type="checkbox"]')!);
  await press(wizard, { repeat: true });
  await press(wizard, { shiftKey: true });
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('2');
  await press(host.querySelector('input[placeholder="API surface name"]')!);
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('3');
  await press(wizard);
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('4');
  await press(wizard);
  expect(createFoundryProject).not.toHaveBeenCalled();
  expect(generateFoundryApi).not.toHaveBeenCalled();
});

it('opens each wizard step at the top without resetting scroll during edits', async () => {
  await start();
  await click('Previous');
  // The wizard owns one scrolling content container around its step panels.
  const scroller = host.querySelector<HTMLDivElement>('.overflow-y-auto')!;
  scroller.scrollTop = 600;
  await click('Next');
  expect(scroller.scrollTop).toBe(0);
  scroller.scrollTop = 180;
  await click('Edit');
  await click('Choose service plan');
  expect(scroller.scrollTop).toBe(180);
  await click('Next');
  expect(scroller.scrollTop).toBe(0);
});
it('browser Back and Forward revisit wizard steps and retain the draft', async () => {
  const router = await start();
  await act(async () => { await router.navigate(-1); });
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('2');
  expect(host.querySelector('input[type="checkbox"]')!.closest('[hidden]')).toBeNull();
  expectDraft();
  await act(async () => { await router.navigate(1); });
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('3');
  expectDraft();
});
it.each(['Back', 'Previous'])('%s returns to tables without cancelling or clearing selections', async label => {
  const router = await start();
  await click(label);
  expect(new URLSearchParams(router.state.location.search).get('view')).toBe('new');
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('2');
  expectDraft();
  await click('Next');
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('3');
});

it('shows services before review and does not create or generate while selecting', async () => {
  const router = await start();
  expect(host.textContent).toContain('Select services');
  expect(host.querySelector('[data-testid="generation-gauge"]')).toBeNull();
  await click('Edit');
  await click('Choose service plan');
  await click('Next');
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('4');
  expect(host.textContent).toContain('Review your project');
  expect(createFoundryProject).not.toHaveBeenCalled();
  expect(generateFoundryApi).not.toHaveBeenCalled();
  expect(host.querySelector('[data-testid="generation-gauge"]')).toBeNull();
  await click('Previous');
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('3');
});

it('starts work and displays the gauge only on final Generate, submitting selected services', async () => {
  vi.mocked(createFoundryProject).mockResolvedValue({ id: 'project', surface_id: 'surface' } as Awaited<ReturnType<typeof createFoundryProject>>);
  let failGeneration!: (error: Error) => void;
  vi.mocked(generateFoundryApi).mockImplementation(() => new Promise((_resolve, reject) => { failGeneration = reject; }));
  HTMLElement.prototype.scrollIntoView = vi.fn();
  await start();
  await click('Edit');
  await click('Choose service plan');
  await click('Next');
  await click('Generate');
  expect(createFoundryProject).toHaveBeenCalledWith(expect.objectContaining({
    selected_tables: ['sales.customer'], table_functions: { 'sales.customer': ['upsert', 'hard_delete', 'select_all'] },
  }));
  expect(generateFoundryApi).toHaveBeenCalledWith('project', 'surface');
  expect(host.querySelector('[data-testid="generation-gauge"]')?.closest('[hidden]')).toBeNull();
  expect(host.querySelector('[data-testid="generation-gauge"]')).not.toBeNull();
  await act(async () => failGeneration(new Error('Generation unavailable')));
  expect(host.textContent).toContain('Generation unavailable');
  expect(host.querySelector('[data-testid="generation-gauge"]')).toBeNull();
  expectDraft();
});

it.each(['Choose incomplete soft delete', 'Clear services'])('keeps invalid selections on Services: %s', async selection => {
  const router = await start();
  await click('Edit');
  await click(selection);
  await click('Next');
  expect(new URLSearchParams(router.state.location.search).get('step')).toBe('3');
  expect(createFoundryProject).not.toHaveBeenCalled();
  expect(generateFoundryApi).not.toHaveBeenCalled();
  expect(host.querySelector('[data-testid="generation-gauge"]')).toBeNull();
});


it('submits the same adapted bulk plan shown in the summary without per-table edits', async () => {
  generatedKeys = true;
  vi.mocked(createFoundryProject).mockResolvedValue({ id: 'project', surface_id: 'surface' } as Awaited<ReturnType<typeof createFoundryProject>>);
  vi.mocked(generateFoundryApi).mockRejectedValue(new Error('Mock generation stopped'));
  HTMLElement.prototype.scrollIntoView = vi.fn();
  await start();
  const row = host.querySelector('section[aria-label="sales.customer"]')!;
  expect(row.textContent).toContain('Insert + Update');
  expect(row.textContent).toContain('Using defaults');
  expect(host.querySelector('section[aria-label="Procedure summary"]')?.textContent).toContain('9 procedures');
  const count = host.querySelector<HTMLInputElement>('section[aria-label="Defaults for all tables"] input[aria-label="Count"]')!;
  await act(async () => count.click());
  expect(host.querySelector('section[aria-label="Procedure summary"]')?.textContent).toContain('8 procedures');
  expect(createFoundryProject).not.toHaveBeenCalled();
  await click('Next');
  expect(host.querySelector('section[aria-label="Procedure summary"]')?.textContent).toContain('8 procedures');
  await click('Generate');
  const payload = vi.mocked(createFoundryProject).mock.calls[0][0];
  expect(payload.table_functions).toEqual({ 'sales.customer': ['hard_delete', 'update_list', 'select_one', 'select_all', 'select_many', 'exists', 'insert', 'update'] });
  expect(generateFoundryApi).toHaveBeenCalledWith('project', 'surface');
});
