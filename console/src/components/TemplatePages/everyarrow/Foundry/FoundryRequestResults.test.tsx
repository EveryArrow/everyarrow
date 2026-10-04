// @vitest-environment jsdom
import { act } from 'react-dom/test-utils';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import type { EADataWindowProps } from '../../../EADataWindow';
import type { ServiceDataRow } from '../../../../serviceDataStore/types';
import { FoundryPagedResults, type FoundrySentRequest } from './FoundryRequestResults';

const captured = vi.hoisted(() => ({ props: undefined as EADataWindowProps<ServiceDataRow> | undefined }));
vi.mock('../../../EADataWindow', () => ({ EADataWindow: (props: EADataWindowProps<ServiceDataRow>) => {
  captured.props = props;
  return <div data-testid="rows">{JSON.stringify(props.data)}</div>;
} }));
vi.mock('../../../../hooks/useFoundryConsole', () => ({ useFoundryProjectEndpoint: vi.fn() }));

let root: Root | undefined;
let host: HTMLDivElement;
beforeEach(() => vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true));
afterEach(async () => {
  await act(async () => root?.unmount());
  root = undefined;
  host?.remove();
  vi.unstubAllGlobals();
});
const schema = { properties: { page_size: { type: 'integer', maximum: 200 } } };
const sent: FoundrySentRequest = {
  request: { url: 'https://example.test/demo/sales/items', method: 'GET', apiKey: 'selected-key',
    headers: [], queryParameters: [{ key: 'filter.name', value: 'a&b + c', disabled: false }] },
  response: { url: 'https://example.test/demo/sales/items', status: 200, statusText: 'OK', ms: 1,
    body: JSON.stringify({ data: [{ name: 'same' }], pagination: { page: 1, page_size: 1,
      total_items: 9, total_pages: 9, has_previous: false, has_next: true } }) },
};

async function mount(onResponse = vi.fn(), initial = sent) {
  host = document.createElement('div');
  document.body.appendChild(host);
  root = createRoot(host);
  await act(async () => root?.render(<FoundryPagedResults sent={initial} schema={schema} onResponse={onResponse} />));
}

it('fills the measured window, preserves duplicate rows and pages through the same authenticated request', async () => {
  const fetcher = vi.fn(async (url: string) => {
    const query = new URL(url).searchParams;
    const page = Number(query.get('page'));
    const size = Number(query.get('page_size'));
    return { status: 200, statusText: 'OK', text: async () => JSON.stringify({
      data: Array.from({ length: Math.min(size, 9 - (page - 1) * size) }, () => ({ name: 'same' })),
      pagination: { page, page_size: size, total_items: 9, total_pages: Math.ceil(9 / size),
        has_previous: page > 1, has_next: page * size < 9 },
    }) };
  });
  vi.stubGlobal('fetch', fetcher);
  const onResponse = vi.fn();
  await mount(onResponse);
  expect(fetcher).not.toHaveBeenCalled();
  await act(async () => captured.props?.onFillSizeChange?.(4));
  expect(captured.props?.data).toHaveLength(4);
  expect(new Set(captured.props?.data?.map(row => row.rowPosition)).size).toBe(4);
  expect(host.textContent).toContain('Page 1 of 3');
  const next = [...host.querySelectorAll('button')].find(button => button.textContent === 'Next')!;
  await act(async () => next.click());
  expect(host.textContent).toContain('Page 2 of 3');
  const [url, init] = (fetcher.mock.calls[fetcher.mock.calls.length - 1] as unknown as [string, RequestInit]);
  expect(new URL(url).searchParams.get('filter.name')).toBe('a&b + c');
  expect(new URL(url).searchParams.get('page_size')).toBe('4');
  expect(init.headers).toMatchObject({ 'x-api-key': 'selected-key' });
  expect(onResponse.mock.calls[onResponse.mock.calls.length - 1]?.[0].url).toBe(url);
  expect(captured.props?.columns.every(column => !column.filterable && !column.editor)).toBe(true);
});

it('aborts the page retrieval when the selected result is removed', async () => {
  const fetcher = vi.fn(() => new Promise<Response>(() => {}));
  vi.stubGlobal('fetch', fetcher);
  await mount();
  await act(async () => captured.props?.onFillSizeChange?.(20));
  const init = (fetcher.mock.calls[0] as unknown as [string, RequestInit])[1];
  expect(init.signal?.aborted).toBe(false);
  await act(async () => root?.unmount());
  root = undefined;
  expect(init.signal?.aborted).toBe(true);
});

it('discovers returned columns after an initially empty result and retains rows on an HTTP failure', async () => {
  const fetcher = vi.fn()
    .mockResolvedValueOnce({ status: 200, statusText: 'OK', text: async () => JSON.stringify({
      data: Array.from({ length: 4 }, () => ({ later: 'new record' })), pagination: { page: 1, page_size: 4,
        total_items: 5, total_pages: 2, has_previous: false, has_next: true },
    }) })
    .mockResolvedValueOnce({ status: 403, statusText: 'Forbidden', text: async () => 'Access denied' });
  vi.stubGlobal('fetch', fetcher);
  const onResponse = vi.fn();
  await mount(onResponse, { ...sent, response: { ...sent.response, body: JSON.stringify({
    data: [], pagination: { page: 1, page_size: 4, total_items: 0, total_pages: 0,
      has_previous: false, has_next: false },
  }) } });
  await act(async () => captured.props?.onFillSizeChange?.(4));
  expect(captured.props?.columns.map(column => column.title)).toEqual(['later']);
  expect(fetcher).toHaveBeenCalledTimes(1);
  const next = [...host.querySelectorAll('button')].find(button => button.textContent === 'Next')!;
  await act(async () => next.click());
  expect(captured.props?.error).toBe('Request failed: 403 Forbidden');
  expect(captured.props?.data).toHaveLength(4);
  expect(onResponse.mock.calls[onResponse.mock.calls.length - 1]?.[0]).toMatchObject({ status: 403, body: 'Access denied' });
});
