// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import NavigationTree from './ZoneRender/NavigationTree';
import ComingSoon from './ComingSoon';
import MenuItem from './MenuItem';
import { ZONE_TYPES } from '../enums/ZoneTypes';
import { buildConsoleNavigation } from '../utils/consoleNavigation';

vi.mock('../projects/useActiveProjectId', () => ({
  useActiveProjectId: () => 'project-p',
}));
vi.mock('../hooks/useCurrentConsoleZoneObjectByPath', () => ({
  useCurrentConsoleZoneObjectByPath: () => ({ name: 'Export' }),
}));

function Location() {
  const location = useLocation();
  return (
    <output>
      {location.pathname}
      {location.search}
    </output>
  );
}

it.each([
  ['Projects', 'EveryArrow', 'projects'],
  ['Event Mgmt', 'Foundry', 'foundry'],
  ['Pipeline', 'DITTOE', 'pipelines'],
  ['Monitoring', 'Perch', 'monitoring'],
  ['Security', 'SAFE', 'security'],
  ['Admin', 'Platform', 'admin'],
])('renders %s above its metadata subtitle %s', async (name, subtitle, path) => {
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () => root.render(<MemoryRouter>
      <MenuItem zoneTypeId={ZONE_TYPES.ZONE_NAV_1} consoleZoneObject={{
        name, navigation_subtitle: subtitle, embedded_path: path, route_path: `/${path}`,
      }} />
    </MemoryRouter>));
    expect(host.querySelector('span.font-bold')?.textContent).toBe(name);
    expect(host.querySelector('span.font-bold')?.parentElement?.classList.contains('text-center')).toBe(true);
    expect(host.querySelector('span.text-slate-300')?.textContent).toBe(subtitle);
    expect(host.querySelector('[title]')?.getAttribute('title')).toBe(`${name} — ${subtitle}`);
  } finally { await act(async () => root.unmount()); }
});

it('renders all nested menu levels and follows the leaf metadata route with project context', async () => {
  const nodes = buildConsoleNavigation(
    [
      {
        id: 'group',
        parent_id: 'root',
        name: 'Custom monitoring',
        target_kind: 'NAVIGATION_GROUP',
      },
      {
        id: 'subgroup',
        parent_id: 'group',
        name: 'Custom subgroup',
        target_kind: 'NAVIGATION_GROUP',
      },
      {
        id: 'leaf',
        parent_id: 'subgroup',
        name: 'Executions',
        embedded_path: 'executions',
        route_path: '/platform/executions',
      },
    ],
    'root'
  );
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () =>
      root.render(
        <MemoryRouter initialEntries={['/platform/users']}>
          <Routes>
            <Route
              path="/:firstNav/:secondNav"
              element={
                <>
                  <NavigationTree nodes={nodes} />
                  <Location />
                </>
              }
            />
          </Routes>
        </MemoryRouter>
      )
    );
    expect(
      Array.from(host.querySelectorAll('summary')).map(
        (item) => item.textContent
      )
    ).toEqual(['Custom monitoring', 'Custom subgroup']);
    await act(async () =>
      host.querySelector<HTMLElement>('div.cursor-pointer')!.click()
    );
    expect(host.querySelector('output')?.textContent).toBe(
      '/platform/executions?project_id=project-p'
    );
  } finally {
    await act(async () => root.unmount());
  }
});

it('uses the zone item title for a shared Coming Soon page', async () => {
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () => root.render(<ComingSoon />));
    expect(host.querySelector('h1')?.textContent).toBe('Export');
    expect(host.textContent).toContain('Coming soon.');
    expect(host.querySelector('button')).toBeNull();
  } finally {
    await act(async () => root.unmount());
  }
});
