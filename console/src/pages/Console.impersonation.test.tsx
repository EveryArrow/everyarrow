// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { SWRConfig } from 'swr';
import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { ConsoleDataLoader } from './Console';
import { useConsoleStore } from '../store/consoleStore';

const mocks = vi.hoisted(() => ({
  query: vi.fn(),
  ensure: vi.fn(),
  revision: 1,
  delegated: true,
}));
vi.mock('../hooks/useBackend', () => ({ sendQuery: mocks.query }));
vi.mock('../components/AuthProvider', () => ({
  AuthProvider: ({ children }: { children: React.ReactNode }) => children,
  useAuth: () => ({ isAuthenticated: true, isInterceptorReady: true }),
}));
vi.mock('../components/ImpersonationProvider', () => ({
  default: ({ children }: { children: React.ReactNode }) => children,
  useImpersonation: () => ({
    view: {
      phase: 'ready',
      status: { status: mocks.delegated ? 'active' : 'none' },
    },
  }),
}));
vi.mock('../services/impersonationTransport', () => ({
  impersonationRevision: () => mocks.revision,
}));
vi.mock('react-router-dom', () => ({
  useParams: () => ({ slug: 'platform' }),
}));
vi.mock('../config/runtimeConfig', () => ({
  getOptionalRuntimeConfig: () => 'platform',
}));
vi.mock('../projects/currentProject', () => ({
  ensureCurrentProject: mocks.ensure,
}));
vi.mock('../projects/useActiveProjectId', () => ({
  useActiveProjectId: () => null,
}));
vi.mock('../components/SocketManager', () => ({
  default: () => <div>Administrator socket</div>,
}));
vi.mock('../components/ConnectionHealthWarmup', () => ({
  default: () => <div>Administrator warmup</div>,
}));
vi.mock('../components/RouteTracker', () => ({
  default: ({ children }: { children: React.ReactNode }) => children,
}));
vi.mock('../components/Loader', () => ({ default: () => <div>Loading</div> }));
vi.mock('../components/Error500Page', () => ({
  default: () => <div>Console error</div>,
}));
vi.mock('./ConsoleHomepage', () => ({
  default: () => {
    const metadata = useConsoleStore((state) => state.consoleMetadata);
    return <output>{JSON.stringify(metadata)}</output>;
  },
}));
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const render = () =>
  act(async () =>
    root.render(
      <SWRConfig
        value={{ provider: () => new Map(), shouldRetryOnError: false }}
      >
        <ConsoleDataLoader />
      </SWRConfig>
    )
  );
beforeEach(() => {
  vi.clearAllMocks();
  mocks.revision = 1;
  mocks.delegated = true;
  useConsoleStore.setState(useConsoleStore.getInitialState(), true);
  mocks.ensure.mockResolvedValue({ id: 'administrator-project' });
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
});
it('loads only effective backend metadata without administrator default-project resolution or worker traffic', async () => {
  mocks.query.mockResolvedValue({
    id: 'console',
    cmd: { zones: [{ name: 'Target menu' }] },
    zones: [],
  });
  await render();
  expect(mocks.ensure).not.toHaveBeenCalled();
  expect(mocks.query).toHaveBeenCalledWith(null, {
    type: 'get_console',
    params: { slug: 'platform', project_id: null },
  });
  expect(host.textContent).toContain('Target menu');
  expect(host.textContent).not.toContain('Administrator');
});
it('fails closed when the backend denies Console metadata, without substituting an administrator menu', async () => {
  mocks.query.mockRejectedValue(new Error('Access denied'));
  await render();
  expect(host.textContent).toContain('No administrator menus are being reused');
  expect(useConsoleStore.getState().userCMD.zones ?? []).toEqual([]);
  expect(host.querySelector('output')).toBeNull();
});
it('discards a late bootstrap result from the previous identity revision', async () => {
  let resolve!: (value: unknown) => void;
  mocks.query.mockImplementation(
    () =>
      new Promise((done) => {
        resolve = done;
      })
  );
  await render();
  mocks.revision = 2;
  await act(async () =>
    resolve({ cmd: { zones: [{ name: 'Stale administrator menu' }] } })
  );
  expect(useConsoleStore.getState().consoleMetadata).toEqual({});
  expect(host.textContent).not.toContain('Stale administrator menu');
});
it('preserves ordinary administrator project bootstrap after a confirmed end', async () => {
  mocks.delegated = false;
  mocks.query.mockResolvedValue({ cmd: { zones: [] } });
  await render();
  expect(mocks.ensure).toHaveBeenCalledOnce();
  expect(mocks.query).toHaveBeenCalledWith(null, {
    type: 'get_console',
    params: { slug: 'platform', project_id: 'administrator-project' },
  });
});
