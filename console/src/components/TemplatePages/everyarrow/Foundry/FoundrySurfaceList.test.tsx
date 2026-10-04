// @vitest-environment jsdom
import { act } from 'react-dom/test-utils';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { FoundrySurfaceList } from './FoundrySurfaceList';
import type { FoundryProjectOverview } from '../../../../hooks/useFoundryConsole';

const projects: FoundryProjectOverview[] = [{ id: 'project', name: 'Default Project', status: 'ACTIVE',
  endpoint_count: 2, created_at: '', updated_at: '', surfaces: ['Sales', 'Accounts'].map((name, index) => ({
    project_id: 'project', surface_id: `surface-${index}`, surface_name: name, description: `${name} description`, status: 'ready',
    status_detail: null, schema_name: 'public', selected_tables: [name], server_name: null,
    server_type: 'Database', endpoint_count: 1, created_at: '', updated_at: '',
  })) }];
let host: HTMLDivElement;
let root: Root;
beforeEach(() => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} });
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(1400);
  vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockReturnValue(300);
  host = document.createElement('div'); document.body.append(host); root = createRoot(host);
});
afterEach(async () => {
  await act(async () => root.unmount()); host.remove(); vi.restoreAllMocks(); vi.unstubAllGlobals();
});

it('shows sorted surface rows, selects and double-clicks the exact surface without row action buttons', async () => {
  // Force viewport sizing between interactions instead of relying on machine timing.
  const frames: FrameRequestCallback[] = [];
  vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => { frames.push(callback); return frames.length; });
  const open = vi.fn(); const select = vi.fn();
  await act(async () => root.render(<FoundrySurfaceList projects={projects} selectedSurfaceId={null}
    onSelectSurface={select} onOpen={open} />));
  await vi.waitFor(() => expect(host.querySelectorAll('.tabulator-row')).toHaveLength(2));
  const rows = Array.from(host.querySelectorAll('.tabulator-row'));
  expect(rows[0].textContent).toContain('Accounts');
  expect(rows[0].textContent).toContain('Accounts description');
  expect(host.textContent).not.toContain('Default Project');
  expect(rows.every(row => row.querySelector('button') === null)).toBe(true);
  const nameCell = rows[0].querySelector('[tabulator-field="surface_name"]')!;
  await act(async () => nameCell.dispatchEvent(new MouseEvent('click', { bubbles: true })));
  expect(select).toHaveBeenLastCalledWith('project', 'surface-1');
  await act(async () => { frames.splice(0).forEach(callback => callback(0)); });
  expect(nameCell.isConnected).toBe(false);
  // Sizing replaces Tabulator rows. Interact with the current DOM, not the detached cell.
  await vi.waitFor(() => expect(host.querySelectorAll('.tabulator-row .tabulator-cell[tabulator-field="workspaceUrl"] a')).toHaveLength(2));
  const currentRows = Array.from(host.querySelectorAll('.tabulator-row'));
  const currentNameCell = currentRows[0].querySelector('[tabulator-field="surface_name"]')!;
  expect(currentNameCell.textContent).toBe('Accounts');
  await act(async () => currentNameCell.dispatchEvent(new MouseEvent('dblclick', { bubbles: true })));
  expect(open).toHaveBeenLastCalledWith('project', 'surface-1');
  const link = currentRows[1].querySelector('a')!;
  const url = new URL(link.href);
  expect(url.searchParams.get('project_id')).toBe('project');
  expect(url.searchParams.get('surface_id')).toBe('surface-0');
  await act(async () => link.click());
  expect(open).toHaveBeenLastCalledWith('project', 'surface-0');
});

it('does not turn empty projects into surface rows', async () => {
  await act(async () => root.render(<FoundrySurfaceList projects={[{ ...projects[0], surfaces: [] }]} selectedSurfaceId={null}
    onSelectSurface={vi.fn()} onOpen={vi.fn()} />));
  await vi.waitFor(() => expect(host.textContent).toContain('No API surfaces configured.'));
  expect(host.querySelectorAll('.tabulator-row')).toHaveLength(0);
});
