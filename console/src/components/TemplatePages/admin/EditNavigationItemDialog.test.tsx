// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import EditNavigationItemDialog from './EditNavigationItemDialog';
import {
  loadZoneAccess,
  type ZoneAccessSnapshot,
} from '../../../services/zoneItemAccess';
vi.mock('../../../hooks/useBackend', () => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));
vi.mock('../../../services/zoneItemAccess', () => ({
  loadZoneAccess: vi.fn(),
}));
vi.mock('../../IconPicker', () => ({ default: () => null }));
vi.mock('../../../store/consoleStore', () => ({
  useConsoleStore: (select: (s: { consoleId: string }) => unknown) =>
    select({ consoleId: '00000000-0000-4000-8000-000000000002' }),
}));
const item = { id: '00000000-0000-4000-8000-000000000001', name: 'Navigation' };
const snapshot: ZoneAccessSnapshot = {
  id: item.id,
  consoleId: '00000000-0000-4000-8000-000000000002',
  name: 'Authoritative',
  description: null,
  icon: 'Settings',
  order: 1,
  protected: null,
  revision: 'a'.repeat(32),
  requirements: [],
  catalog: [],
};
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const save = vi.fn();
const close = vi.fn();
beforeEach(() => {
  vi.clearAllMocks();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  vi.mocked(loadZoneAccess).mockResolvedValue(snapshot);
  save.mockResolvedValue(undefined);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
});
async function render() {
  await act(async () =>
    root.render(
      <EditNavigationItemDialog
        open
        item={item}
        onSave={save}
        onOpenChange={close}
      />
    )
  );
}
async function submit() {
  await act(async () =>
    document
      .querySelector('form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
  );
}
it('loads authoritative values and preserves existing requirements by default', async () => {
  await render();
  await submit();
  expect(save).toHaveBeenCalledWith(
    expect.objectContaining({
      name: 'Authoritative',
      revision: snapshot.revision,
      protectionMode: 'preserve',
      capabilityIds: [],
    })
  );
  expect(close).toHaveBeenCalledWith(false);
});
it('keeps failed or stale saves open with an actionable error', async () => {
  save.mockRejectedValue(
    new Error('Console item changed. Reopen the editor before saving.')
  );
  await render();
  await submit();
  expect(document.querySelector('[role=alert]')?.textContent).toContain(
    'Reopen'
  );
  expect(close).not.toHaveBeenCalled();
});
it('denied snapshot access disables saving', async () => {
  vi.mocked(loadZoneAccess).mockRejectedValue(
    new Error('Administrator access required')
  );
  await render();
  await submit();
  expect(document.querySelector('[role=alert]')?.textContent).toContain(
    'Administrator'
  );
  expect(save).not.toHaveBeenCalled();
});
