// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import useSWR, { SWRConfig } from 'swr';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import ZoneWizard from './ZoneWizard';
import {
  createZoneItem,
  loadZoneCreationOptions,
} from '../../services/zoneItemAccess';
const state = vi.hoisted(() => ({
  changes: {
    name: 'New item',
    description: null,
    ui_icon: 'LuSettings',
    menu_order: 1,
    revision: 'a'.repeat(32),
    protectionMode: 'capability' as const,
    capabilityIds: ['capability'],
  },
}));
vi.mock('../../services/zoneItemAccess', () => ({
  createZoneItem: vi.fn(),
  loadZoneCreationOptions: vi.fn(),
}));
vi.mock('../../store/consoleStore', () => ({
  useConsoleStore: (select: (s: { consoleId: string }) => unknown) =>
    select({ consoleId: 'console' }),
}));
vi.mock('../TemplatePages/admin/EditNavigationItemDialog', () => ({
  default: ({
    open,
    onSave,
  }: {
    open: boolean;
    onSave: (value: typeof state.changes) => Promise<void>;
  }) =>
    open ? (
      <button
        onClick={() => {
          void onSave(state.changes).catch(() => undefined);
        }}
      >
        Save new item
      </button>
    ) : null,
}));
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const close = vi.fn(),
  fetched = vi.fn();
function Bootstrap() {
  useSWR(['get_console', {}], fetched, { dedupingInterval: 0 });
  return null;
}
beforeEach(() => {
  vi.clearAllMocks();
  fetched.mockResolvedValue({});
  vi.mocked(createZoneItem).mockReset();
  vi.mocked(loadZoneCreationOptions).mockResolvedValue({
    consoleId: 'console',
    catalog: [],
    zones: [
      { id: 'nav', name: 'Navigation', kind: 'NAV_LEVEL_1' },
      { id: 'toolbar', name: 'Toolbar', kind: 'TOOLBAR' },
    ],
    items: [
      {
        id: 'source',
        name: 'Existing page',
        zoneId: 'nav',
        zoneKind: 'NAV_LEVEL_1',
        kind: 'ROUTE',
        parentId: null,
      },
      {
        id: 'action',
        name: 'Existing action',
        zoneId: 'toolbar',
        zoneKind: 'TOOLBAR',
        kind: 'TOOLBAR_ACTION',
        parentId: 'source',
      },
    ],
  });
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
});
async function render(zoneTypeId = 0) {
  await act(async () =>
    root.render(
      <SWRConfig value={{ provider: () => new Map() }}>
        <Bootstrap />
        <ZoneWizard isOpen zoneTypeId={zoneTypeId} onClose={close} />
      </SWRConfig>
    )
  );
}
async function select(label: string, value: string) {
  await act(async () => {
    const element = document.querySelector<HTMLSelectElement>(
      'select[aria-label="' + label + '"]'
    )!;
    element.value = value;
    element.dispatchEvent(new Event('change', { bubbles: true }));
  });
}
async function click(label: string) {
  await act(async () => {
    [...document.querySelectorAll('button')]
      .find((b) => b.textContent === label)!
      .click();
  });
}
it('creates through canonical owner with explicit requirements and refreshes the active cache', async () => {
  await render();
  await select('Existing page, group or action', 'source');
  await click('Configure access');
  expect(fetched).toHaveBeenCalledTimes(1);
  await click('Save new item');
  expect(createZoneItem).toHaveBeenCalledWith('console', {
    ...state.changes,
    source_item_id: 'source',
    console_zone_id: 'nav',
    parent_id: null,
  });
  expect(fetched).toHaveBeenCalledTimes(2);
  expect(close).toHaveBeenCalledOnce();
});
it('does not close or refresh after a failed create', async () => {
  vi.mocked(createZoneItem).mockRejectedValue(new Error('Denied'));
  await render();
  await select('Existing page, group or action', 'source');
  await click('Configure access');
  await click('Save new item');
  expect(close).not.toHaveBeenCalled();
  expect(fetched).toHaveBeenCalledTimes(1);
});
it('offers only toolbar actions for a toolbar destination and requires a parent', async () => {
  await render(3);
  const options = document.querySelector<HTMLSelectElement>(
    'select[aria-label="Existing page, group or action"]'
  )!;
  expect(options.textContent).toContain('Existing action');
  expect(options.textContent).not.toContain('Existing page');
  await select('Existing page, group or action', 'action');
  expect(
    [...document.querySelectorAll('button')].find(
      (b) => b.textContent === 'Configure access'
    )!.disabled
  ).toBe(true);
  await select('Parent', 'source');
  await click('Configure access');
  await click('Save new item');
  expect(createZoneItem).toHaveBeenCalledWith(
    'console',
    expect.objectContaining({
      parent_id: 'source',
      console_zone_id: 'toolbar',
      source_item_id: 'action',
    })
  );
});
