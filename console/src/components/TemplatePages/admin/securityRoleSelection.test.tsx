// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import AdminRoles from './roles';
const data = vi.hoisted(() => ({
  roles: [
    {
      role_id: 'role-1',
      role_name: 'Managed',
      role_description: null,
      scope: 'PLATFORM',
      is_mutable_in_ux: false,
    },
  ],
  policy: vi.fn(),
}));
vi.mock('../../../hooks/useBackend', () => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));
vi.mock('../../../hooks/useRoles', () => ({
  default: () => ({ data: data.roles, isLoading: false, mutate: vi.fn() }),
}));
vi.mock('../../../hooks/useRoleTemplates', () => ({
  default: () => ({ data: [], isLoading: false, mutate: vi.fn() }),
}));
vi.mock('../../../hooks/useToolbarAction', () => ({
  useToolbarAction: vi.fn(),
}));
vi.mock('react-custom-events', () => ({ useCustomEventListener: vi.fn() }));
vi.mock('../../../store/securityRolesStore', () => ({
  useSecurityRolesStore: (
    select: (s: { setSelectedRole: typeof data.policy }) => unknown
  ) => select({ setSelectedRole: data.policy }),
}));
vi.mock('./RoleDialog', () => ({ default: () => null }));
vi.mock('./RoleCapabilityEditor', () => ({
  default: ({ role }: { role: { role_name: string } }) => (
    <output>{role.role_name}</output>
  ),
}));
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const render = () =>
  act(async () =>
    root.render(
      <MemoryRouter initialEntries={['/security/roles?role_id=role-1']}>
        <AdminRoles />
      </MemoryRouter>
    )
  );
beforeEach(() => {
  data.roles = [
    {
      role_id: 'role-1',
      role_name: 'Managed',
      role_description: null,
      scope: 'PLATFORM',
      is_mutable_in_ux: false,
    },
  ];
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
});
it('selects only an available linked role and retains its recorded scope', async () => {
  await render();
  expect(host.querySelector('output')?.textContent).toBe('Managed');
  expect(host.textContent).toContain('PLATFORM');
});
it('clears a linked role after it is no longer returned', async () => {
  await render();
  data.roles = [];
  await render();
  expect(host.querySelector('output')).toBeNull();
});
it('allows normal selection after following a role link', async () => {
  data.roles.push({
    role_id: 'role-2',
    role_name: 'Other',
    role_description: null,
    scope: 'PLATFORM',
    is_mutable_in_ux: false,
  });
  await render();
  await act(async () => {
    [...host.querySelectorAll('tbody tr')]
      .find((row) => row.textContent?.includes('Other'))!
      .dispatchEvent(new MouseEvent('click', { bubbles: true }));
  });
  expect(host.querySelector('output')?.textContent).toBe('Other');
});
