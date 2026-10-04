// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import Foundry from './index';

const fixtures = vi.hoisted(() => ({
  project: { id: '94c7147b-43e0-4326-a027-72094a66503f', name: 'Demo', status: 'ready',
    surface_name: 'Sales', selected_tables: ['sales.customer'], surfaces: [{ surface_id: 'sales' }] },
  collection: { info: { name: 'Sales' }, item: [{ name: 'Customers', item: [
    { name: 'First', request: { method: 'GET', url: 'https://example.test/first' } },
    { name: 'Second', request: { method: 'GET', url: 'https://example.test/second' } },
  ] }] },
  lookup: vi.fn(),
}));
vi.mock('../../../../hooks/useBackend', () => ({ default: vi.fn(), useBackend: vi.fn() }));
vi.mock('../../../../utils/keycloak-auth', () => ({ default: {} }));
vi.mock('../../../../config/runtimeConfig', () => ({ getRuntimeConfig: () => 'https://example.test' }));
vi.mock('./FoundryToolbarBindings', () => ({ FoundryToolbarBindings: () => null }));
vi.mock('../../../../hooks/useFoundryConsole', async importOriginal => ({
  ...await importOriginal<typeof import('../../../../hooks/useFoundryConsole')>(),
  useFoundryProjects: () => ({ data: [fixtures.project], isLoading: false }),
  useFoundryProject: () => ({ data: fixtures.project, isLoading: false }),
  useFoundryProjectEndpoints: () => ({ data: [
    { id: 'first', route_path: '/first', http_method: 'GET' },
    { id: 'second', route_path: '/second', http_method: 'GET' },
  ] }),
  useFoundryPostmanCollection: () => ({ data: fixtures.collection }),
  useFoundryProjectEndpoint: (projectId?: string, endpointId?: string) => {
    fixtures.lookup(projectId, endpointId);
    return { data: undefined, isLoading: !!endpointId };
  },
}));

it('keeps the master tree mounted and scrolled while endpoint routes change', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const router = createMemoryRouter([{ path: '/foundry', element: <Foundry /> }], {
    initialEntries: [`/foundry?view=detail&project_id=${fixtures.project.id}&projectId=${fixtures.project.id}&surface_id=sales`],
  });
  try {
    await act(async () => root.render(<RouterProvider router={router} />));
    const nav = host.querySelector('nav')!;
    expect(nav).not.toBeNull();
    nav.scrollTop = 400;
    for (const id of ['first', 'second']) {
      const button = [...nav.querySelectorAll('button')].find(item => item.textContent?.toLowerCase().includes(id))!;
      await act(async () => button.click());
      expect(new URLSearchParams(router.state.location.search).get('endpointId')).toBe(id);
      expect(host.querySelector('nav')).toBe(nav);
      expect(nav.scrollTop).toBe(400);
      expect(nav.textContent).toContain('Second');
      expect(host.textContent).toContain(`https://example.test/${id}`);
    }
    // A legacy link without a surface must still resolve it before rendering.
    await act(async () => { await router.navigate(`/foundry?view=endpoint&project_id=${fixtures.project.id}&projectId=${fixtures.project.id}&endpointId=first`); });
    expect(fixtures.lookup).toHaveBeenLastCalledWith(fixtures.project.id, 'first');
    expect(host.querySelector('nav')).toBeNull();
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});
