// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterEach, expect, it, vi } from 'vitest';
import Projects from './index';
import { activeProjectId } from '../../../../projects/activeProject';

vi.mock('../../../../projects/useProjects', () => ({
  useProjects: () => ({ isLoading: false, data: [{
    id: 'project-1', name: 'Demo', status: 'ACTIVE', is_default: true,
    updated_at: '2026-09-18T00:00:00Z',
  }] }),
  refreshProjectCaches: vi.fn(),
}));
vi.mock('../../../../projects/projectService', () => ({ createProject: vi.fn(), archiveProject: vi.fn() }));
vi.mock('../../../../projects/currentProject', () => ({ ensureCurrentProject: vi.fn() }));
afterEach(() => { sessionStorage.clear(); vi.unstubAllGlobals(); });

it.each(['/projects', '/projects/project-1', '/projects/not-authorized'])('keeps %s on the project list without mounting the tree workspace', async path => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const router = createMemoryRouter([{ path: '/projects/:secondNav?', element: <Projects /> }], { initialEntries: [path] });
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () => root.render(<RouterProvider router={router} />));
    expect(router.state.location.pathname).toBe('/projects');
    expect(host.querySelector('h1')?.textContent).toBe('Projects');
    expect(host.querySelector('aside')).toBeNull();
    expect(activeProjectId()).toBe(path === '/projects/project-1' ? 'project-1' : null);
    const card = [...host.querySelectorAll('button')].find(button => button.textContent?.includes('Demo'))!;
    await act(async () => card.click());
    expect(activeProjectId()).toBe('project-1');
    expect(router.state.location.pathname).toBe('/projects');
    expect(host.textContent).toContain('Current');
  } finally { await act(async () => root.unmount()); }
});
