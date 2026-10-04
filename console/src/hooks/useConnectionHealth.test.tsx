// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { useConnectionHealth } from './useConnectionHealth';
import { sendEvent } from './useBackend';
import type CustomerServer from '../models/everyarrow/CustomerServer';
import type { SupportedServer } from '../models/everyarrow/SupportedServer';

vi.mock('./useBackend', () => ({ sendEvent: vi.fn() }));
const supported: SupportedServer[] = [{ id: 22, name: 'PostgreSQL', type: 'Database', icon: '', properties: [] }];
const servers: CustomerServer[] = [901, 902, 903].map(id => ({
  id, name: String(id), type: 'Database', server_type: 'PostgreSQL', supported_server_id: 22,
  connection_details: {}, additional_properties: {}, created_at: new Date(), updated_at: null,
}));
function Consumer({ name }: { name: string }) {
  const { connectionHealthById } = useConnectionHealth(servers, supported);
  return <output data-name={name}>{JSON.stringify(connectionHealthById)}</output>;
}

it('warms with bounded concurrency, publishes individual results, and shares probes and fresh cache', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.useFakeTimers();
  const pending: Array<{ resolve: () => void; reject: () => void }> = [];
  vi.mocked(sendEvent).mockImplementation(() => new Promise((resolve, reject) => {
    pending.push({ resolve: () => resolve({}), reject: () => reject(new Error('offline')) });
  }));
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () => root.render(<Consumer name="startup" />));
    await act(async () => vi.advanceTimersByTimeAsync(250));
    expect(sendEvent).toHaveBeenCalledTimes(2);
    await act(async () => pending[0].resolve());
    expect(host.textContent).toContain('"901":"working"');
    expect(host.textContent).toContain('"902":"checking"');
    expect(sendEvent).toHaveBeenCalledTimes(3);
    await act(async () => root.render(<><Consumer name="startup" /><Consumer name="wizard" /></>));
    await act(async () => vi.advanceTimersByTimeAsync(250));
    expect(sendEvent).toHaveBeenCalledTimes(3);
    await act(async () => { pending[1].reject(); pending[2].resolve(); });
    expect(host.querySelector('[data-name="wizard"]')?.textContent).toContain('"902":"failing"');
    expect(host.querySelector('[data-name="wizard"]')?.textContent).toContain('"903":"working"');
    await act(async () => root.render(<Consumer name="reopened" key="fresh" />));
    await act(async () => vi.advanceTimersByTimeAsync(250));
    expect(sendEvent).toHaveBeenCalledTimes(3);
  } finally {
    await act(async () => root.unmount());
    vi.useRealTimers();
    vi.unstubAllGlobals();
  }
});
