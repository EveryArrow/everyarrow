import { afterEach, expect, it, vi } from 'vitest';
import { sendFoundryRequest, type FoundryBrowserRequest } from './sendFoundryRequest';

afterEach(() => vi.unstubAllGlobals());
const request: FoundryBrowserRequest = {
  url: 'https://example.test/rows', method: 'GET', apiKey: 'selected-key',
  queryParameters: [{ key: 'filter.name', value: 'a&b + c', disabled: false }],
  headers: [{ key: 'Authorization', value: 'Bearer {{bearerToken}}' },
    { key: 'X-Ignored', value: 'disabled', disabled: true }],
};

it('sends encoded GET parameters and selected authentication through the existing URL', async () => {
  const fetcher = vi.fn().mockResolvedValue({ status: 200, statusText: 'OK', text: async () => '{"data":[]}' });
  vi.stubGlobal('fetch', fetcher);
  const controller = new AbortController();
  const result = await sendFoundryRequest({ ...request, body: 'not a GET body' }, controller.signal);
  const [url, init] = fetcher.mock.calls[0];
  expect(new URL(url).searchParams.get('filter.name')).toBe('a&b + c');
  expect(init.headers).toEqual({ 'Content-Type': 'application/json', 'x-api-key': 'selected-key' });
  expect(init.body).toBeUndefined();
  expect(init.signal).toBe(controller.signal);
  expect(result.url).toBe(url);
  expect(JSON.parse(result.body)).toEqual({ data: [] });
});

it('preserves write payloads and non-JSON failure responses', async () => {
  const fetcher = vi.fn().mockResolvedValue({ status: 400, statusText: 'Bad Request', text: async () => 'Invalid request' });
  vi.stubGlobal('fetch', fetcher);
  const result = await sendFoundryRequest({ ...request, method: 'PATCH', body: '{"id":7}',
    headers: [{ key: 'Authorization', value: 'Bearer explicit-token' }] });
  expect(fetcher.mock.calls[0][1].body).toBe('{"id":7}');
  expect(fetcher.mock.calls[0][1].headers.Authorization).toBe('Bearer explicit-token');
  expect(result.status).toBe(400);
  expect(result.body).toBe('Invalid request');
});

it('rejects unresolved enabled parameters before making a request', async () => {
  const fetcher = vi.fn();
  vi.stubGlobal('fetch', fetcher);
  await expect(sendFoundryRequest({ ...request,
    queryParameters: [{ key: 'id', value: '{{id}}', disabled: false }],
  })).rejects.toThrow('Fill in');
  expect(fetcher).not.toHaveBeenCalled();
});

it('preserves the exact JSON response text including bigint and precise decimals', async () => {
  const body = '{"id":9007199254740993, "amount":123456789012345.6789}\n';
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 200, statusText: 'OK', text: async () => body }));
  expect((await sendFoundryRequest(request)).body).toBe(body);
});
