// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import AdminConfiguration from './index';
import { loadConfiguration, saveConfiguration } from './service';
import type { Configuration } from './model';

vi.mock('./service', () => ({
  loadConfiguration: vi.fn(),
  saveConfiguration: vi.fn(),
  loadHistory: vi.fn().mockResolvedValue([]),
}));
const snapshot: Configuration = {
  revision: 1,
  loadedRevision: 0,
  managedLoadingEnabled: true,
  rows: [
    {
      name: 'EA_QUEUE_ENABLED',
      label: 'Queue enabled',
      category: 'Platform',
      description: 'Queue control',
      target: 'event-manager',
      activation: 'Restart Event Manager',
      owner: 'Event Manager',
      type: 'boolean',
      editable: true,
      secret: false,
      savedValue: 'true',
      activeValue: 'true',
      source: 'Database',
      status: 'Restart required',
    },
    {
      name: 'DB_PASSWORD',
      label: 'Database password',
      category: 'Platform',
      description: '',
      target: 'none',
      activation: 'Host procedure',
      owner: 'Bootstrap',
      type: 'text',
      editable: false,
      secret: true,
      savedValue: null,
      activeValue: null,
      source: 'External',
      status: 'Existing owner',
    },
    {
      name: 'DB_HOST',
      label: 'Database host',
      category: 'Platform',
      description: '',
      target: 'none',
      activation: 'Host procedure',
      owner: 'Bootstrap',
      type: 'text',
      editable: false,
      secret: false,
      savedValue: null,
      activeValue: null,
      source: 'External',
      status: 'Existing owner',
    },
  ],
};
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
beforeEach(async () => {
  vi.clearAllMocks();
  vi.mocked(loadConfiguration).mockResolvedValue(structuredClone(snapshot));
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  await act(async () => root.render(<AdminConfiguration />));
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
});
function button(text: string) {
  const found = [...host.querySelectorAll('button')].find((item) =>
    item.textContent?.includes(text)
  );
  if (!found) throw new Error(`Missing button ${text}`);
  return found;
}
async function changeQueue() {
  const select = host.querySelector<HTMLSelectElement>(
    'select[aria-label="Proposed EA_QUEUE_ENABLED"]'
  )!;
  await act(async () => {
    select.value = 'false';
    select.dispatchEvent(new Event('change', { bubbles: true }));
  });
}
it('shows only editable settings and omits the empty Docker category', async () => {
  expect(host.textContent).toContain('Queue enabled');
  expect(host.textContent).not.toContain('Database password');
  expect(host.textContent).not.toContain('Database host');
  expect(
    [...host.querySelectorAll('button')].some(
      (item) => item.textContent === 'Docker'
    )
  ).toBe(false);
  await act(async () => button('Overview').click());
  expect(host.textContent).toContain('1 editable settings');
  expect(host.textContent).not.toContain('3 definitions');
});

it('does not misrepresent a denied initial load as an empty configuration catalog', async () => {
  await act(async () => root.unmount());
  vi.mocked(loadConfiguration).mockRejectedValue(new Error('Access denied'));
  root = createRoot(host);
  await act(async () => root.render(<AdminConfiguration />));
  expect(host.textContent).toContain('Access denied');
  expect(host.textContent).toContain('Configuration could not be loaded');
  expect(host.textContent).not.toContain('No settings match this view');
  expect(host.querySelector('table')).toBeNull();
});
it('stages edits until review, sends the revision, and reports pending activation after save', async () => {
  vi.mocked(saveConfiguration).mockResolvedValue({ ...snapshot, revision: 2 });
  expect(host.querySelector('[aria-label="Proposed DB_PASSWORD"]')).toBeNull();
  await changeQueue();
  expect(saveConfiguration).not.toHaveBeenCalled();
  await act(async () => button('Review 1 changes').click());
  await act(async () => button('Save & prepare activation').click());
  expect(saveConfiguration).toHaveBeenCalledWith(
    expect.any(AbortController),
    1,
    [{ name: 'EA_QUEUE_ENABLED', value: 'false' }]
  );
  expect(host.textContent).toContain('Saved revision 2');
  expect(host.textContent).toContain('no containers were restarted');
});
it('preserves the draft on failure and requires re-review when a reload finds a newer revision', async () => {
  vi.mocked(saveConfiguration).mockRejectedValue(
    new Error('Configuration changed')
  );
  await changeQueue();
  await act(async () => button('Review 1 changes').click());
  await act(async () => button('Save & prepare activation').click());
  expect(host.textContent).toContain('Your draft has been retained');
  expect(host.querySelector<HTMLSelectElement>('select')?.value).toBe('false');
  vi.mocked(loadConfiguration).mockResolvedValue({ ...snapshot, revision: 3 });
  await act(async () => button('Reload').click());
  expect(button('Save & prepare activation').disabled).toBe(true);
  expect(host.textContent).toContain('The saved revision changed');
});
