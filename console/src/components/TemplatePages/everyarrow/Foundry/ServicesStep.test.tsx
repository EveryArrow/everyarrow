// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ServicesStep } from './ServicesStep';
import { ServiceOptions } from './ServiceOptions';
import {
  ALL_FUNCTIONS,
  DEFAULT_FUNCTIONS,
  getEffectiveFunctions,
  type FunctionType,
} from './functionTypes';
import {
  plannedFoundryFunctions,
  supportedFoundryFunctions,
} from './resourceFunctionCapabilities';

let host: HTMLDivElement;
let root: Root;
const resources = Array.from({ length: 105 }, (_, index) => ({
  key: `public.table${index}`,
  resourceProperties: {
    constraintMetadata: 'jdbc',
    primaryKeys: 'id',
    databaseOwnedColumns: index === 0 ? 'id' : '',
    foreignKeys: '',
    resourceType: 'TABLE',
  },
}));
function Harness() {
  const [defaults, setDefaults] = useState<FunctionType[]>(DEFAULT_FUNCTIONS);
  const [overrides, setOverrides] = useState<Record<string, FunctionType[]>>(
    {}
  );
  const tables = resources.map((resource) => ({
    key: resource.key,
    relationships: [],
    functions: plannedFoundryFunctions(
      resource,
      getEffectiveFunctions(resource.key, defaults, overrides)
    ),
  }));
  const change = (key: string, functions: FunctionType[]) =>
    setOverrides((previous) => ({ ...previous, [key]: functions }));
  return (
    <ServicesStep
      tables={tables}
      config={{
        globalFunctions: defaults,
        tableFunctionOverrides: overrides,
        onTableFunctionsChange: change,
      }}
      onDefaultsChange={setDefaults}
      onApplyAll={() => setOverrides({})}
      onReset={(key) =>
        setOverrides((previous) => {
          const next = { ...previous };
          delete next[key];
          return next;
        })
      }
      renderDetails={(key) => (
        <ServiceOptions
          selected={tables.find((table) => table.key === key)!.functions}
          available={supportedFoundryFunctions(
            resources.find((resource) => resource.key === key)!,
            ALL_FUNCTIONS
          )}
          relationships={[]}
          onChange={(functions) => change(key, functions)}
        />
      )}
    />
  );
}
beforeEach(async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  await act(async () => root.render(<Harness />));
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  vi.unstubAllGlobals();
});
const section = (name: string) =>
  host.querySelector<HTMLElement>(`section[aria-label="${name}"]`)!;
async function clickButton(label: string, scope: HTMLElement = host) {
  const button = Array.from(scope.querySelectorAll('button')).find(
    (item) => item.textContent === label
  )!;
  expect(button).toBeDefined();
  await act(async () => button.click());
}
async function toggle(label: string, scope: HTMLElement) {
  const input = Array.from(
    scope.querySelectorAll<HTMLInputElement>('input')
  ).find((item) => item.getAttribute('aria-label') === label)!;
  expect(input).not.toBeNull();
  await act(async () => input.click());
}
it('renders every table without pagination and automatically adapts generated keys', () => {
  expect(section('public.table104')).not.toBeNull();
  expect(section('public.table0').textContent).toContain('Insert + Update');
  expect(section('public.table0').textContent).toContain('Adapted');
  expect(section('public.table1').textContent).toContain('Upsert');
  expect(section('Procedure summary').textContent).toContain('841 procedures');
});
it('preserves overrides on default changes, resets them, and confirms applying defaults to all', async () => {
  const first = section('public.table1');
  await clickButton('Edit', first);
  expect(first.querySelector('button')?.getAttribute('aria-expanded')).toBe(
    'true'
  );

  await toggle('Insert + Update', first);
  expect(first.textContent).toContain('Customized');
  await toggle('Upsert', section('Defaults for all tables'));
  expect(first.textContent).toContain('Insert + Update');
  expect(section('public.table2').textContent).toContain('Writes: Off');
  await clickButton('Apply to all tables…');
  await clickButton('Keep customizations');
  expect(first.textContent).toContain('Customized');
  await clickButton('Reset to defaults', first);
  expect(first.textContent).toContain('Using defaults');
  expect(first.textContent).toContain('Writes: Off');
  await toggle('Upsert', first);
  await clickButton('Apply to all tables…');
  await clickButton('Replace all');
  expect(first.textContent).toContain('Using defaults');
  expect(first.textContent).toContain('Writes: Off');
});
it('counts all tables under search and flags soft deletion without substituting hard deletion', async () => {
  const before = section('Procedure summary').textContent;
  const input = host.querySelector<HTMLInputElement>('input[type="search"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(
      HTMLInputElement.prototype,
      'value'
    )!.set!.call(input, 'table104');
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  expect(section('public.table1')).toBeNull();
  expect(section('Procedure summary').textContent).toBe(before);
  await toggle('Soft Delete', section('Defaults for all tables'));
  expect(section('public.table104').textContent).toContain('Soft Delete');
  expect(section('public.table104').textContent).not.toContain('Hard Delete');
  expect(host.querySelector('[role="alert"]')?.textContent).toContain(
    'deletion boolean column'
  );
});
