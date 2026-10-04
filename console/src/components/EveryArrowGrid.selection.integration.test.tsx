// @vitest-environment jsdom
import { act } from 'react-dom/test-utils';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { EveryArrowGrid } from './EveryArrowGrid';

it('enables Select All after refreshed resources become available', async () => {
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} });
  const host = document.createElement('div');
  document.body.appendChild(host);
  const root = createRoot(host);
  const changed = vi.fn();
  const columns = [{ field: 'name' as const, title: 'Table' }];
  type Row = { id: number; name: string; owned: boolean };
  const selectable = (row: Row) => !row.owned;
  const render = async (data: Row[]) => {
    await act(async () => {
      root.render(<EveryArrowGrid ariaLabel="Resources" data={data} columns={columns}
        getRowId={row => row.id} selection="multiple" showSelectionColumn
        isRowSelectable={selectable} onSelectionChange={changed} />);
      await new Promise(resolve => setTimeout(resolve, 100));
    });
  };
  try {
    await render([{ id: 1, name: 'released', owned: true }]);
    await vi.waitFor(() => expect(host.querySelector<HTMLInputElement>('[aria-label="Select all rows"]')?.disabled).toBe(true));
    const available = { id: 1, name: 'released', owned: false };
    await render([available]);
    await vi.waitFor(() => expect(host.querySelector<HTMLInputElement>('[aria-label="Select all rows"]')?.disabled).toBe(false));
    await act(async () => host.querySelector<HTMLInputElement>('[aria-label="Select all rows"]')!.click());
    expect(changed).toHaveBeenLastCalledWith([available]);
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});

it('bulk selection excludes unavailable rows with real Tabulator', async () => {
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} });
  const host = document.createElement('div');
  document.body.appendChild(host);
  const root = createRoot(host);
  const changed = vi.fn();
  try {
    await act(async () => {
      root.render(<EveryArrowGrid ariaLabel="Selection" data={[{id: 1, name: 'owned'}, {id: 2, name: 'available'}]}
        columns={[{field: 'name', title: 'Table'}]} getRowId={row => row.id} selection="multiple"
        showSelectionColumn isRowSelectable={row => row.id !== 1} onSelectionChange={changed} />);
      await new Promise(resolve => setTimeout(resolve, 100));
    });
    await vi.waitFor(() => expect(host.querySelector('.tabulator-header input[type="checkbox"]')).not.toBeNull());
    await act(async () => {
      (host.querySelector('.tabulator-header input[type="checkbox"]') as HTMLInputElement).click();
    });
    expect(changed).toHaveBeenLastCalledWith([{id: 2, name: 'available'}]);
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});
