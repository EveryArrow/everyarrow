// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { EffectiveAccess } from './userRoles';
import { loadPrincipalEffectiveCapabilities } from '../../../services/securityCapabilities';
const context = vi.hoisted(() => ({ project: 'project-1' }));
vi.mock('../../../hooks/useBackend', () => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));
vi.mock('../../../services/securityCapabilities', async (original) => ({
  ...(await original<
    typeof import('../../../services/securityCapabilities')
  >()),
  loadPrincipalEffectiveCapabilities: vi.fn(),
}));
vi.mock('../../../projects/useActiveProjectId', () => ({
  useActiveProjectId: () => context.project,
}));
vi.mock('../../../store/consoleStore', () => ({
  useConsoleStore: (select: (s: { consoleId: string }) => unknown) =>
    select({ consoleId: 'console' }),
}));
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const render = () =>
  act(async () =>
    root.render(
      <MemoryRouter>
        <EffectiveAccess principalId="principal" refreshVersion={0} />
      </MemoryRouter>
    )
  );
beforeEach(() => {
  vi.clearAllMocks();
  context.project = 'project-1';
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  vi.mocked(loadPrincipalEffectiveCapabilities).mockResolvedValue([]);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
});
async function projectMode() {
  await act(async () => {
    const select = host.querySelector('select')!;
    select.value = 'project';
    select.dispatchEvent(new Event('change', { bubbles: true }));
  });
}
it('changes the actual query when project inspection is selected', async () => {
  await render();
  expect(
    vi.mocked(loadPrincipalEffectiveCapabilities).mock.lastCall?.[2]
  ).toEqual({ consoleId: 'console', projectId: null });
  await projectMode();
  expect(
    vi.mocked(loadPrincipalEffectiveCapabilities).mock.lastCall?.[2]
  ).toEqual({ consoleId: 'console', projectId: 'project-1' });
  expect(host.textContent).toContain('not a verified authorization decision');
});
it('drops stale project replies and shows denied access', async () => {
  await render();
  let finish!: (value: never[]) => void;
  vi.mocked(loadPrincipalEffectiveCapabilities).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = resolve;
      })
  );
  await projectMode();
  context.project = 'project-2';
  vi.mocked(loadPrincipalEffectiveCapabilities).mockRejectedValueOnce(
    new Error('Scope access denied')
  );
  await render();
  await act(async () => finish([]));
  expect(host.querySelector('[role=alert]')?.textContent).toBe(
    'Scope access denied'
  );
  expect(
    vi.mocked(loadPrincipalEffectiveCapabilities).mock.lastCall?.[2].projectId
  ).toBe('project-2');
});
