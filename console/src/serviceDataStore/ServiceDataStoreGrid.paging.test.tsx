// @vitest-environment jsdom
import { act } from 'react-dom/test-utils';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { EADataWindowProps } from '../components/EADataWindow';
import type { ServiceBinding, ServiceDataRow, ServiceDataStoreDefinition } from './types';
import { ServiceDataStore } from './ServiceDataStore';
import { ServiceDataStoreGrid } from './ServiceDataStoreGrid';

const captured = vi.hoisted(() => ({ props: undefined as EADataWindowProps<ServiceDataRow> | undefined }));
vi.mock('../components/EADataWindow', () => ({
  EADataWindow: (props: EADataWindowProps<ServiceDataRow>) => {
    captured.props = props;
    return <div data-testid="grid">{JSON.stringify(props.data)}</div>;
  },
}));

let root: Root | undefined;
let host: HTMLDivElement;
afterEach(async () => {
  if (root) await act(async () => root?.unmount());
  host?.remove();
  root = undefined;
});

const definition: ServiceDataStoreDefinition<ServiceDataRow> = {
  name: 'Rows', key: ['id'], services: { retrieve: { type: 'generated.read' } },
  columns: [{ field: 'id', filterable: true, sortable: true }],
};

describe('ServiceDataStoreGrid server pages', () => {
  it.each([4, 20, 100])('requests the measured fill of %i rows without repeating it', async (fill) => {
    const execute = vi.fn(async (_binding: ServiceBinding, params: ServiceDataRow) => {
      const size = Number(params.page_size ?? 50);
      return { data: Array.from({ length: size }, (_, id) => ({ id })), pagination: {
        page: 1, page_size: size, total_items: 500, total_pages: Math.ceil(500 / size),
        has_previous: false, has_next: true,
      } };
    });
    const store = new ServiceDataStore(definition, { execute });
    host = document.createElement('div');
    document.body.appendChild(host);
    root = createRoot(host);
    await act(async () => root?.render(<ServiceDataStoreGrid definition={definition} dataStore={store} serverPaging />));
    expect(execute).not.toHaveBeenCalled();
    await act(async () => captured.props?.onFillSizeChange?.(fill));
    expect(execute.mock.calls[execute.mock.calls.length - 1]?.[1]).toEqual({ page: 1, page_size: fill });
    expect(captured.props?.data).toHaveLength(fill);
    expect(execute).toHaveBeenCalledTimes(1);
    const count = execute.mock.calls.length;
    await act(async () => captured.props?.onFillSizeChange?.(fill));
    expect(execute).toHaveBeenCalledTimes(count);
  });

  it('uses server totals, navigates through the same binding and resets filters to page one', async () => {
    const execute = vi.fn(async (_binding: ServiceBinding, params: ServiceDataRow) => {
      const page = Number(params.page ?? 1);
      return { data: [{ id: page }], pagination: {
        page, page_size: 1, total_items: 3, total_pages: 3,
        has_previous: page > 1, has_next: page < 3,
      } };
    });
    const store = new ServiceDataStore(definition, { execute });
    host = document.createElement('div');
    document.body.appendChild(host);
    root = createRoot(host);
    const params = { project_id: 'project-a' };
    await act(async () => root?.render(<ServiceDataStoreGrid definition={definition} dataStore={store} retrieveParams={params} />));
    expect(host.textContent).toContain('Page 1 of 3');
    expect(captured.props?.pagination).toBe(false);
    expect(captured.props?.filterMode).toBe('remote');
    expect(captured.props?.columns[0]?.sortable).toBe(false);
    const next = [...host.querySelectorAll('button')].find((button) => button.textContent === 'Next');
    await act(async () => next?.click());
    expect(execute.mock.calls[execute.mock.calls.length - 1]?.[1]).toEqual({ project_id: 'project-a', page: 2, page_size: 1 });
    expect(host.textContent).toContain('Page 2 of 3');
    await act(async () => captured.props?.onFilterChange?.([{ field: 'id', operator: 'equals', value: 0 }]));
    expect(execute.mock.calls[execute.mock.calls.length - 1]?.[1]).toEqual({ project_id: 'project-a', page: 1, page_size: 1, 'filter.id': 0 });
    expect(host.querySelector('nav')?.nextElementSibling?.getAttribute('data-testid')).toBe('grid');
    await act(async () => store.update(1, { note: 'unsaved' }));
    expect(next?.disabled).toBe(true);
  });
});
