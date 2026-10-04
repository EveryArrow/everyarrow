// @vitest-environment jsdom
import { act } from 'react-dom/test-utils';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { EveryArrowGrid } from './EveryArrowGrid';

it('publishes typed header filters with real Tabulator in remote mode', async () => {
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} });
  const host = document.createElement('div');
  document.body.appendChild(host);
  const root = createRoot(host);
  const changed = vi.fn();
  try {
    await act(async () => {
      root.render(<EveryArrowGrid ariaLabel="Remote filter test" data={[{ id: 1, name: 'alpha' }]} columns={[{ field: 'name', title: 'Name', filterable: true }]}
        getRowId={(row) => row.id} filterMode="remote" showHeaderFilters onFilterChange={changed} />);
      await new Promise((resolve) => setTimeout(resolve, 100));
    });
    await vi.waitFor(() => expect(host.querySelector('.tabulator-header-filter input')).not.toBeNull());
    const input = host.querySelector('.tabulator-header-filter input') as HTMLInputElement;
    await act(async () => {
      input.value = 'needle';
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, key: 'e' }));
      await new Promise((resolve) => setTimeout(resolve, 400));
    });
    expect(changed).toHaveBeenLastCalledWith([{ field: 'name', operator: 'equals', value: 'needle' }]);
    await act(async () => {
      input.value = '';
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, key: 'Backspace' }));
      await new Promise((resolve) => setTimeout(resolve, 400));
    });
    expect(changed).toHaveBeenLastCalledWith([]);
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});
