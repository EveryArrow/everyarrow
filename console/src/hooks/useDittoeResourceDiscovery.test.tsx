// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { SWRConfig } from 'swr';
import { expect, it, vi } from 'vitest';
import { useUserStore } from '../store/userStore';
import { sendQuery } from './useBackend';
import {
  useDittoeResourceFields,
  useWizardFieldLoader,
} from './useDittoeResourceDiscovery';

vi.mock('./useBackend', () => ({ sendQuery: vi.fn() }));
const reference = {
  customer_server_id: 91,
  resource_name: 'Orders',
  identity_properties: { schema: 'Sales' },
};
const response = {
  contract_version: 1,
  resource_reference: reference,
  fields: [{ name: 'id', data_type: 'Integer', nullable: false }],
};

it('reuses expanded fields through SWR, isolates roles, and propagates cancellation', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  useUserStore.setState({ userInfo: { principal_id: 'principal' } });
  vi.mocked(sendQuery).mockResolvedValue(response);
  let load!: ReturnType<typeof useWizardFieldLoader>;
  function Probe() {
    load = useWizardFieldLoader(true);
    useDittoeResourceFields('project', 'SOURCE', reference);
    return null;
  }
  const host = document.createElement('div');
  const root = createRoot(host);
  const cache = new Map();
  try {
    await act(async () =>
      root.render(
        <SWRConfig value={{ provider: () => cache }}>
          <Probe />
        </SWRConfig>
      )
    );
    expect(sendQuery).toHaveBeenCalledTimes(1);
    await act(async () => {
      await load('project', 'SOURCE', reference, new AbortController());
    });
    expect(sendQuery).toHaveBeenCalledTimes(1);
    const controller = new AbortController();
    await act(async () => {
      await load('project', 'TARGET', reference, controller);
    });
    expect(sendQuery).toHaveBeenCalledTimes(2);
    expect(vi.mocked(sendQuery).mock.calls[1][0]).toBe(controller);
    await act(async () => {
      await load('project', 'TARGET', reference, new AbortController());
    });
    expect(sendQuery).toHaveBeenCalledTimes(2);
    const cancelled = new AbortController();
    cancelled.abort();
    await expect(
      load('project', 'TARGET', reference, cancelled)
    ).rejects.toMatchObject({ name: 'AbortError' });
    expect(sendQuery).toHaveBeenCalledTimes(2);
    await act(async () => {
      useUserStore.setState({
        userInfo: { principal_id: 'another-principal' },
      });
    });
    await act(async () => {
      await load('project', 'TARGET', reference, new AbortController());
    });
    expect(sendQuery).toHaveBeenCalledTimes(4); // New principal refetches SOURCE and TARGET.
  } finally {
    await act(async () => root.unmount());
    useUserStore.setState({ userInfo: {} });
    vi.unstubAllGlobals();
  }
});
