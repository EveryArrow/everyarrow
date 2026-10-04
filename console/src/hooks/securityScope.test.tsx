// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { SWRConfig } from 'swr';
import { expect, it, vi } from 'vitest';
import useUsers from './useUsers';
import useRoles from './useRoles';
import useUserRoles from './useUserRoles';
import { sendQuery } from './useBackend';
vi.mock('./useBackend', () => ({ sendQuery: vi.fn(async () => []) }));
vi.mock('../store/userStore', () => ({
  useUserStore: (
    select: (s: { userInfo: { principal_id: string } }) => unknown
  ) => select({ userInfo: { principal_id: 'actor' } }),
}));
vi.mock('../store/consoleStore', () => ({
  useConsoleStore: (select: (s: { consoleId: string }) => unknown) =>
    select({ consoleId: 'console' }),
}));
function Probe() {
  useUsers();
  useRoles();
  useUserRoles('target');
  return null;
}
it('identity, role and assignment inventory queries explicitly avoid selected-project injection', async () => {
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () =>
      root.render(
        <SWRConfig value={{ provider: () => new Map() }}>
          <Probe />
        </SWRConfig>
      )
    );
    const requests = vi.mocked(sendQuery).mock.calls.map((call) => call[1]);
    for (const type of [
      'get_principals',
      'get_roles',
      'get_principal_role_assignments',
    ])
      expect(requests).toContainEqual(
        expect.objectContaining({
          type,
          params: expect.objectContaining({ project_id: null }),
        })
      );
  } finally {
    await act(async () => root.unmount());
  }
});
