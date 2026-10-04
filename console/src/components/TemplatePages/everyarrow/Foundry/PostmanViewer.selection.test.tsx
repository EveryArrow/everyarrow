// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import PostmanViewer from './PostmanViewer';

it('sends numeric form edits without rounding large keys or decimal amounts', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const fetchMock = vi.fn().mockResolvedValue({ status: 200, statusText: 'OK', text: async () => '{}' });
  vi.stubGlobal('fetch', fetchMock);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  try {
    await act(async () => root.render(<PostmanViewer collection={{ item: [{ name: 'Update',
      request: { method: 'PATCH', url: 'https://example.test/items', body: { raw: '{"id":0,"amount":0}' } },
    }] }} />));
    await act(async () => (host.querySelector('nav button') as HTMLButtonElement).click());
    const inputs = host.querySelectorAll<HTMLInputElement>('input[type="number"]');
    const setValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!;
    for (const [index, value] of ['9007199254740993', '123456789012345.6789'].entries()) {
      await act(async () => {
        setValue.call(inputs[index], value);
        inputs[index].dispatchEvent(new Event('input', { bubbles: true }));
      });
    }
    await act(async () => [...host.querySelectorAll('button')].find(button => button.textContent?.includes('Send Request'))!.click());
    expect(fetchMock.mock.calls[0][1].body).toBe('{\n  "id": 9007199254740993,\n  "amount": 123456789012345.6789\n}');
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});

it.each(['[]', '{"id":7,"part":"x&y"}'])('sends list query %s without adding a GET body', async value => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const fetchMock = vi.fn().mockResolvedValue({ status: 200, statusText: 'OK',
    text: async () => '{"rows":[],"unmatchedKeys":[],"matchedCount":0}' });
  vi.stubGlobal('fetch', fetchMock);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  try {
    await act(async () => root.render(<PostmanViewer collection={{ item: [{
      name: 'List read', request: { method: 'GET', url: { raw: 'https://example.test/items',
        query: [{ key: 'ids', value }] } },
    }] }} />));
    await act(async () => (host.querySelector('nav button') as HTMLButtonElement).click());
    const send = Array.from(host.querySelectorAll('button')).find(button => button.textContent?.includes('Send Request'))!;
    await act(async () => send.click());
    const sent = new URL(fetchMock.mock.calls[0][0]);
    expect(sent.searchParams.getAll('ids')).toEqual([value]);
    expect(fetchMock.mock.calls[0][1]).not.toHaveProperty('body');
    expect(host.textContent).toContain('unmatchedKeys');
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});

it.each([
  ['POST', 'items_insert', '{"MixedCase":null,"value":0,"created_at":"","enabled":false}'],
  ['PATCH', 'items_update', '{"OrderNumber":0,"Revision":2,"note":null}'],
  ['DELETE', 'items_delete', '{"OrderNumber":0,"Revision":2}'],
  ['POST', 'items_insert', '[{"MixedCase":null},{"MixedCase":"literal"}]'],
  ['PATCH', 'items_update_list', '{"ids":[],"changes":{}}'],
  ['PATCH', 'items_update', '{"id":9007199254740993,"amount":123456789012345.6789}'],
  ['PATCH', 'items_update_list', '{"ids":[9007199254740993],"changes":{"amount":0.10000000000000001}}'],
])('preserves the generated %s %s body without name-based inference', async (method, name, body) => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const fetchMock = vi.fn().mockResolvedValue({ status: 200, statusText: 'OK', text: async () => '{}' });
  vi.stubGlobal('fetch', fetchMock);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  try {
    await act(async () => root.render(<PostmanViewer collection={{ info: { name: 'Bodies' }, item: [
      { name, request: { method, url: 'https://example.test/items', body: { raw: body } } },
      { name: 'items_upsert', request: { method: 'POST', url: '/other', body: { raw: '{"unexpected":"other endpoint"}' } } },
    ] }} />));
    const endpoint = Array.from(host.querySelectorAll('nav button')).find(button => button.textContent === `${method}${name}`)!;
    await act(async () => (endpoint as HTMLButtonElement).click());
    const send = Array.from(host.querySelectorAll('button')).find(button => button.textContent?.includes('Send Request'))!;
    await act(async () => send.click());
    expect(fetchMock.mock.calls[0][1].body).toBe(body);
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});

it('follows externally selected requests for endpoint links and back navigation', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const first = { name: 'First', request: { method: 'GET', url: '/first' } };
  const second = { name: 'Second', request: { method: 'GET', url: '/second' } };
  const collection = { info: { name: 'Links' }, item: [first, second] };
  const onSelect = vi.fn();
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const show = async (request: typeof first | null) => {
    await act(async () => root.render(<PostmanViewer collection={collection}
      selectedRequest={request} onSelectRequest={onSelect} />));
  };
  try {
    await show(second);
    expect(host.querySelector('h1')?.textContent).toBe('Second');
    await act(async () => (host.querySelector('nav button') as HTMLButtonElement).click());
    expect(onSelect).toHaveBeenCalledWith(first);
    await show(first);
    expect(host.querySelector('h1')?.textContent).toBe('First');
    await show(second);
    expect(host.querySelector('h1')?.textContent).toBe('Second');
    await show(null);
    expect(host.textContent).toContain('Endpoint request unavailable');
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});

it('sends the displayed GET URL after enabling a generated optional parameter', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const fetchMock = vi.fn().mockResolvedValue({ status: 200, statusText: 'OK', text: async () => '[]' });
  vi.stubGlobal('fetch', fetchMock);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  try {
    const definition = vi.fn((_request: unknown, tab: string) => <p>{tab} definition</p>);
    await act(async () => root.render(<PostmanViewer renderDefinition={definition} collection={{ info: { name: 'Filters' }, item: [{
      name: 'Filtered read', request: { method: 'GET', url: {
        raw: 'https://example.test/items', query: [{ key: 'name', value: 'A/B & C', disabled: true }],
      } },
    }] }} />));
    await act(async () => (host.querySelector('nav button') as HTMLButtonElement).click());
    expect(definition).not.toHaveBeenCalled();
    const toggle = host.querySelector<HTMLInputElement>('input[aria-label="Include name"]');
    expect(toggle?.checked).toBe(false);
    await act(async () => toggle!.click());
    const expected = 'https://example.test/items?name=A%2FB+%26+C';
    expect(host.textContent).toContain(expected);
    const send = Array.from(host.querySelectorAll('button')).find(button => button.textContent?.includes('Send Request'))!;
    await act(async () => send.click());
    expect(fetchMock).toHaveBeenCalledOnce();
    expect(fetchMock.mock.calls[0][0]).toBe(expected);
    expect(fetchMock.mock.calls[0][1].method).toBe('GET');
    expect(fetchMock.mock.calls[0][1]).not.toHaveProperty('body');
    const schemaTab = Array.from(host.querySelectorAll('button[role="tab"]')).find(button => button.textContent === 'Schema')!;
    await act(async () => (schemaTab as HTMLButtonElement).click());
    expect(definition).toHaveBeenCalled();
    expect(host.textContent).toContain('schema definition');
    const requestTab = Array.from(host.querySelectorAll('button[role="tab"]')).find(button => button.textContent === 'Request')!;
    await act(async () => (requestTab as HTMLButtonElement).click());
    expect(host.querySelector<HTMLInputElement>('input[aria-label="Include name"]')?.checked).toBe(true);
    expect(host.textContent).toContain(expected);
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});

it('isolates identical-body GET endpoints and ignores a previous endpoint response', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  let completeFirst!: (response: Response) => void;
  const firstResponse = new Promise<Response>(resolve => { completeFirst = resolve; });
  const response = (body: string) => ({ status: 200, statusText: 'OK', text: async () => body } as Response);
  const fetchMock = vi.fn()
    .mockReturnValueOnce(firstResponse)
    .mockResolvedValueOnce(response('{"value":"second-only"}'));
  vi.stubGlobal('fetch', fetchMock);
  const collection = {
    info: { name: 'Selection test' },
    item: [
      { name: 'Second', request: { method: 'GET', url: 'https://example.test/second' } },
      { name: 'First', request: { method: 'GET', url: 'https://example.test/first' } },
    ],
  };
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const click = async (label: string) => {
    const button = Array.from(host.querySelectorAll('button'))
      .find(candidate => candidate.textContent?.includes(label));
    expect(button).toBeDefined();
    await act(async () => button!.click());
  };
  try {
    await act(async () => root.render(<PostmanViewer collection={collection} />));
    expect(Array.from(host.querySelectorAll('nav button')).map(button => button.textContent))
      .toEqual(['GETFirst', 'GETSecond']);
    await click('First');
    await click('Send Request');
    await click('Second');
    await act(async () => { completeFirst(response('{"value":"first-only"}')); });
    expect(host.textContent).not.toContain('first-only');
    await click('Send Request');
    expect(host.textContent).toContain('second-only');
    await click('First');
    expect(host.textContent).not.toContain('second-only');
    expect(fetchMock.mock.calls.map(call => call[0]))
      .toEqual(['https://example.test/first', 'https://example.test/second']);
    await act(async () => root.render(<PostmanViewer collection={{ info: { name: 'Other project' }, item: [] }} />));
    expect(host.textContent).toContain('Select an endpoint');
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});
