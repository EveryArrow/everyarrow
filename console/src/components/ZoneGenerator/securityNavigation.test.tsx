// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import ZoneGenerator from './index';
import { ZONE_TYPES } from '../../enums/ZoneTypes';
import type { ConsoleZoneModel } from '../../models/ConsoleZoneModel';
import { useAppStore } from '../../store/appStore';
import { useZoneStore } from '../../store/useZoneStore';

vi.mock('../ContentRender', () => ({
  default: function LocationContent() {
    const location = useLocation();
    return (
      <output>
        {location.pathname}
        {location.search}
      </output>
    );
  },
}));
vi.mock('../ToolbarRender', () => ({
  default: () => <div>Metadata toolbar</div>,
}));
vi.mock('../ZoneRender', () => ({
  default: ({ zoneTypeId }: { zoneTypeId: number }) => (
    <nav data-zone={zoneTypeId} />
  ),
}));
vi.mock('../../hooks/useCurrentConsoleZoneObjectByPath', () => ({
  useCurrentConsoleZoneObjectByPath: () => currentItem,
}));
let currentItem = { id: 'security', layout_override: { hasNav2: true } };

it('follows a moved leaf alias and selects its primary ancestor', async () => {
  const zones = [
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_1,
      console_zone_objects: [
        { id: 'platform', embedded_path: 'platform', route_path: '/platform' },
      ],
    },
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_2,
      console_zone_objects: [
        {
          id: 'monitoring',
          parent_id: 'platform',
          embedded_path: 'monitoring',
          target_kind: 'NAVIGATION_GROUP',
        },
        {
          id: 'executions',
          parent_id: 'monitoring',
          embedded_path: 'executions',
          route_path: '/platform/executions',
          route_aliases: ['/analyze/reports'],
        },
      ],
    },
  ] as ConsoleZoneModel[];
  useAppStore.setState({ selectedFirstNav: {}, selectedSecondNav: {} });
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () =>
      root.render(
        <MemoryRouter initialEntries={['/analyze/reports?project_id=p']}>
          <Routes>
            <Route
              path="/:firstNav/:secondNav?"
              element={<ZoneGenerator zoneMetadata={zones} />}
            />
          </Routes>
        </MemoryRouter>
      )
    );
    expect(host.querySelector('output')?.textContent).toBe(
      '/platform/executions?project_id=p'
    );
    expect(useAppStore.getState().selectedFirstNav.id).toBe('platform');
  } finally {
    await act(async () => root.unmount());
    useAppStore.setState({ selectedFirstNav: {}, selectedSecondNav: {} });
  }
});

it('follows the metadata route for Connections after it moves beneath Operations', async () => {
  const zones = [
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_1,
      console_zone_objects: [
        { id: 'ops', embedded_path: 'operations', name: 'Operations' },
      ],
    },
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_2,
      console_zone_objects: [
        {
          id: 'connections',
          parent_id: 'ops',
          embedded_path: 'connections',
          route_path: '/operations/connections',
          name: 'Connections',
        },
      ],
    },
  ] as ConsoleZoneModel[];
  useAppStore.setState({ selectedFirstNav: {}, selectedSecondNav: {} });
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () =>
      root.render(
        <MemoryRouter initialEntries={['/connections?project_id=p']}>
          <Routes>
            <Route
              path="/:firstNav/:secondNav?"
              element={<ZoneGenerator zoneMetadata={zones} />}
            />
          </Routes>
        </MemoryRouter>
      )
    );
    expect(host.querySelector('output')?.textContent).toBe(
      '/operations/connections?project_id=p'
    );
    expect(useAppStore.getState().selectedFirstNav.id).toBe('ops');
  } finally {
    await act(async () => root.unmount());
    useAppStore.setState({ selectedFirstNav: {}, selectedSecondNav: {} });
  }
});

it('honors Security nav2 metadata instead of hiding the sidebar in React', async () => {
  const zones = [
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_1,
      console_zone_objects: [
        { id: 'security', embedded_path: 'security', name: 'Security' },
      ],
    },
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_2,
      console_zone_objects: [
        {
          id: 'keys',
          parent_id: 'security',
          embedded_path: 'api-keys',
          name: 'API Keys',
        },
      ],
    },
    { zone_type_id: ZONE_TYPES.ZONE_TOOLBAR, console_zone_objects: [] },
  ] as ConsoleZoneModel[];
  useAppStore.setState({ selectedFirstNav: {}, selectedSecondNav: {} });
  useZoneStore.setState({
    layoutConfig: {
      hasNav1: false,
      hasNav2: false,
      hasToolbar: false,
      hasFooter: false,
    },
  });
  const host = document.createElement('div');
  const root = createRoot(host);
  const render = () => (
    <MemoryRouter initialEntries={['/security/api-keys']}>
      <Routes>
        <Route
          path="/:firstNav/:secondNav"
          element={<ZoneGenerator zoneMetadata={zones} />}
        />
      </Routes>
    </MemoryRouter>
  );
  try {
    await act(async () => root.render(render()));
    expect(
      host.querySelector(`nav[data-zone="${ZONE_TYPES.ZONE_NAV_2}"]`)
    ).not.toBeNull();
    currentItem = { ...currentItem, layout_override: { hasNav2: false } };
    await act(async () => root.render(render()));
    expect(
      host.querySelector(`nav[data-zone="${ZONE_TYPES.ZONE_NAV_2}"]`)
    ).toBeNull();
  } finally {
    await act(async () => root.unmount());
    currentItem = { id: 'security', layout_override: { hasNav2: true } };
    useAppStore.setState({ selectedFirstNav: {}, selectedSecondNav: {} });
  }
});
