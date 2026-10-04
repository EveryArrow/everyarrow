// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import useSWR, { useSWRConfig } from 'swr';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import ImpersonationProvider, {
  useImpersonation,
} from './ImpersonationProvider';
import AdminUsers from './TemplatePages/admin/users';
import { useUserStore } from '../store/userStore';
import type { ImpersonationStatus } from '../services/impersonationContract';
import type User from '../models/User';
import { refreshProjectCaches } from '../projects/useProjects';

const mocks = vi.hoisted(() => ({
  status: vi.fn(),
  start: vi.fn(),
  end: vi.fn(),
  reset: vi.fn(),
  disconnect: vi.fn(),
}));
vi.mock('../services/impersonation', () => ({ impersonationApi: mocks }));
vi.mock('../services/resetConsoleIdentity', () => ({
  resetConsoleIdentity: mocks.reset,
}));
vi.mock('./AuthProvider', () => ({
  useAuth: () => ({ isAuthenticated: true, isInterceptorReady: true }),
}));
vi.mock('../hooks/useBackend', () => ({
  usesLocalServiceProxy: () => false,
  sendEvent: vi.fn(),
}));
vi.mock('../store/socketStore', () => ({
  useSocketStore: {
    getState: () => ({
      disconnectSocket: mocks.disconnect,
      clearMessageQueue: vi.fn(),
    }),
  },
}));
vi.mock('../hooks/useUsers', () => ({
  default: () => ({ data: [], mutate: vi.fn() }),
}));
vi.mock('../hooks/useToolbarAction', () => ({ useToolbarAction: vi.fn() }));
vi.mock('react-custom-events', () => ({ useCustomEventListener: vi.fn() }));
vi.mock('./TemplatePages/admin/CreatePlatformUserDialog', () => ({
  default: () => null,
}));
vi.mock('./TemplatePages/admin/EditPlatformUserDialog', () => ({
  default: () => null,
}));
vi.mock('./EADataWindow', () => ({
  EADataWindow: ({
    onSelectionChange,
  }: {
    onSelectionChange: (rows: User[]) => void;
  }) => (
    <button
      onClick={() =>
        onSelectionChange([
          {
            principal_id: '10000000-0000-4000-8000-000000000002',
            display_name: 'Target user',
          },
        ])
      }
    >
      Select target
    </button>
  ),
}));

const admin = {
  principal_id: '10000000-0000-4000-8000-000000000001',
  customer_id: '10000000-0000-4000-8000-000000000003',
  display_name: 'Administrator',
};
const user = {
  ...admin,
  principal_id: '10000000-0000-4000-8000-000000000002',
  display_name: 'Target user',
};
const idle: ImpersonationStatus = {
  status: 'none',
  can_start: true,
  administrator: admin,
};
const active: ImpersonationStatus = {
  status: 'active',
  can_start: false,
  administrator: admin,
  effective_user: user,
  administrator_id: admin.principal_id,
  effective_principal_id: user.principal_id,
  customer_id: admin.customer_id,
  session_id: '10000000-0000-4000-8000-000000000004',
  expires_at: '2026-09-20T23:00:00Z',
};
const channels: FakeChannel[] = [];
const currentChannel = () => channels[channels.length - 1];
class FakeChannel {
  onmessage: ((event: { data: unknown }) => void) | null = null;
  postMessage = vi.fn();
  close = vi.fn();
  constructor() {
    channels.push(this);
  }
}
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
function Workspace() {
  const session = useImpersonation();
  return (
    <>
      <AdminUsers />
      <input aria-label="Unfinished draft" defaultValue="" />
      <output>{session?.view.revision}</output>
    </>
  );
}
const render = () =>
  act(async () =>
    root.render(
      <MemoryRouter>
        <ImpersonationProvider>
          <Workspace />
        </ImpersonationProvider>
      </MemoryRouter>
    )
  );
const click = async (label: string) => {
  const button = [...host.querySelectorAll('button')].find(
    (node) => node.textContent === label
  );
  expect(button, label).toBeDefined();
  await act(async () => button!.click());
};
beforeEach(() => {
  vi.clearAllMocks();
  vi.stubGlobal('BroadcastChannel', FakeChannel);
  vi.spyOn(window, 'confirm').mockReturnValue(true);
  mocks.status.mockResolvedValue(idle);
  mocks.start.mockResolvedValue(active);
  mocks.end.mockResolvedValue(undefined);
  useUserStore.setState({
    userInfo: { ...admin, email: 'administrator@example.invalid' },
  });
  localStorage.clear();
  sessionStorage.clear();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('uses ordinary loading until initial identity verification finishes, without a startup splash', async () => {
  let resolveStatus!: (status: ImpersonationStatus) => void;
  mocks.status.mockReturnValue(
    new Promise<ImpersonationStatus>((resolve) => {
      resolveStatus = resolve;
    })
  );
  await render();
  expect(host.textContent).not.toContain('Opening your workspace');
  expect(host.textContent).not.toContain('Verifying your Console session');
  expect(host.textContent).not.toContain('EveryArrow Console');
  expect(host.querySelector('button')).toBeNull();
  expect(host.querySelector('input')).toBeNull();
  expect(mocks.reset).not.toHaveBeenCalled();
  await act(async () => resolveStatus(idle));
  expect(host.querySelector('input')).not.toBeNull();
  expect(host.textContent).not.toContain('Verifying your Console session');
});

it('keeps initial status failures in Console recovery without implying impersonation', async () => {
  mocks.status.mockRejectedValue(new Error('HTTP 405'));
  await render();
  expect(host.textContent).toContain('EveryArrow Console');
  expect(host.textContent).toContain('Unable to connect to your workspace');
  expect(host.textContent).not.toContain('End impersonation');
  expect(host.textContent).not.toContain('Acting as');
  expect(host.querySelector('input')).toBeNull();
  expect(mocks.reset).not.toHaveBeenCalled();
  mocks.status.mockResolvedValue(idle);
  await click('Verify status');
  expect(host.textContent).not.toContain('Unable to connect to your workspace');
  expect(host.querySelector('input')).not.toBeNull();
});

it('does not offer End when an ordinary session temporarily loses connectivity', async () => {
  await render();
  mocks.status.mockRejectedValue(new Error('offline'));
  await act(async () => window.dispatchEvent(new Event('focus')));
  expect(host.textContent).not.toContain('End impersonation');
  expect(host.textContent).toContain('Protected actions remain paused');
  expect(host.querySelector('input')).not.toBeNull();
});

it('offers Act as user only with backend eligibility and requires target confirmation of real changes', async () => {
  await render();
  await click('Select target');
  vi.mocked(window.confirm).mockReturnValue(false);
  await click('Act as user');
  expect(window.confirm).toHaveBeenCalledWith(
    expect.stringMatching(
      /Target user[\s\S]*real changes[\s\S]*Unfinished edits/
    )
  );
  expect(mocks.start).not.toHaveBeenCalled();
});
it('does not offer the action based on an administrator-looking name', async () => {
  mocks.status.mockResolvedValue({ ...idle, can_start: false });
  await render();
  expect(host.textContent).not.toContain('Act as user');
});
it('shows both server identities and persistent accessible end on reload', async () => {
  mocks.status.mockResolvedValue(active);
  await render();
  expect(host.textContent).toContain('Acting as Target user');
  expect(host.textContent).toContain('Administrator: Administrator');
  expect(
    host.querySelector('section[aria-label="Impersonation session"]')
  ).not.toBeNull();
  expect(useUserStore.getState().userInfo).toEqual(user); // No inherited administrator email/token fields.
  expect(mocks.disconnect).toHaveBeenCalled();
  expect(localStorage.length).toBe(0);
  expect(sessionStorage.length).toBe(0);
});
it('keeps End available when server expiry/revocation pauses all target UI', async () => {
  mocks.status.mockResolvedValue({ ...active, status: 'invalid' });
  await render();
  expect(host.textContent).toContain('server reports this session is invalid');
  mocks.status.mockResolvedValue(idle);
  await click('End impersonation');
  expect(mocks.end).toHaveBeenCalledOnce();
  expect(useUserStore.getState().userInfo.principal_id).toBe(
    admin.principal_id
  );
});
it('failed end keeps the effective identity and does not discard drafts', async () => {
  mocks.status.mockResolvedValue(active);
  await render();
  const draft = host.querySelector('input')!;
  draft.value = 'keep this draft';
  const resets = mocks.reset.mock.calls.length;
  mocks.end.mockRejectedValue(new Error('offline'));
  await click('End impersonation');
  expect(host.textContent).toContain('End could not be confirmed');
  expect(useUserStore.getState().userInfo.principal_id).toBe(user.principal_id);
  expect(host.querySelector('input')?.value).toBe('keep this draft');
  expect(mocks.reset).toHaveBeenCalledTimes(resets);
});
it('a cross-tab message fetches server status and protects drafts until approved', async () => {
  await render();
  host.querySelector('input')!.value = 'unfinished';
  mocks.status.mockResolvedValue(active);
  await act(async () => currentChannel().onmessage?.({ data: 'changed' }));
  expect(host.textContent).toContain('session changed');
  expect(host.querySelector('input')?.value).toBe('unfinished');
  expect(useUserStore.getState().userInfo.principal_id).toBe(
    admin.principal_id
  );
  await click('Continue with server identity');
  expect(useUserStore.getState().userInfo.principal_id).toBe(user.principal_id);
  expect(host.querySelector('input')?.value).toBe('');
  expect(mocks.reset).toHaveBeenLastCalledWith(true);
});
it('successful start broadcasts only an invalidation signal, not target/session data', async () => {
  await render();
  await click('Select target');
  mocks.status.mockResolvedValue(active);
  await click('Act as user');
  expect(mocks.start).toHaveBeenCalledWith(user.principal_id);
  expect(currentChannel().postMessage).toHaveBeenCalledWith('changed');
  expect(currentChannel().postMessage.mock.calls).toEqual([['changed']]);
  expect(host.textContent).toContain('Acting as Target user');
});

it('refreshes project data in the actual identity workspace cache', async () => {
  const fetcher = vi.fn().mockResolvedValue([]);
  function Projects() {
    const { mutate } = useSWRConfig();
    useSWR(['platform-projects', false], fetcher, { dedupingInterval: 0 });
    return (
      <button
        onClick={() => {
          void refreshProjectCaches(mutate);
        }}
      >
        Refresh projects
      </button>
    );
  }
  await act(async () =>
    root.render(
      <MemoryRouter>
        <ImpersonationProvider>
          <Projects />
        </ImpersonationProvider>
      </MemoryRouter>
    )
  );
  expect(fetcher).toHaveBeenCalledTimes(1);
  await click('Refresh projects');
  expect(fetcher).toHaveBeenCalledTimes(2);
});
