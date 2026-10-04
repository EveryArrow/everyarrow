// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, useLocation } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import SecurityWorkspace from './index';

vi.mock('../../admin/applications', () => ({ default: () => <div>Navigation screen</div> }));
vi.mock('../../admin/users', () => ({ default: () => <div>Principals screen</div> }));
vi.mock('../../admin/userRoles', () => ({ default: () => <div>Assignments screen</div> }));
vi.mock('../../admin/roles', () => ({ default: () => <div>Roles screen</div> }));
vi.mock('../APIKeys/APIKeys', () => ({ default: () => <div>Keys screen</div> }));
vi.mock('./SecuredObjects', () => ({ default: () => <div>Secured Objects screen</div> }));
function Path() { const location = useLocation(); return <output>{location.pathname}{location.search}</output>; }

it.each([
  ['applications', 'Navigation'], ['users', 'Principals'], ['user-roles', 'Assignments'], ['roles', 'Roles'], ['api-keys', 'Keys'],
  ['secured-objects', 'Secured Objects'],
])('opens the existing %s route without a page-owned navigation bar', async (path, screen) => {
  const host = document.createElement('div'); const root = createRoot(host);
  try {
    await act(async () => root.render(<MemoryRouter initialEntries={[`/security/${path}`]}><SecurityWorkspace /></MemoryRouter>));
    expect(host.textContent).toContain(`${screen} screen`);
    expect(host.querySelector('nav')).toBeNull();
    expect(host.querySelector('button')).toBeNull();
  } finally { await act(async () => root.unmount()); }
});

it('retains the default principals route and query parameters', async () => {
  const host = document.createElement('div'); const root = createRoot(host);
  try {
    await act(async () => root.render(<MemoryRouter initialEntries={['/security?project_id=project']}><SecurityWorkspace /><Path /></MemoryRouter>));
    expect(host.querySelector('output')?.textContent).toBe('/security/users?project_id=project');
  } finally { await act(async () => root.unmount()); }
});
