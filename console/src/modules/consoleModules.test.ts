import { describe, expect, it } from 'vitest';

import {
  compareConsoleNavigationItems,
  isConsoleZoneObjectVisibleInPrimaryNavigation,
  isProjectScopedConsolePath,
  normalizeConsoleRoutePath,
} from './consoleModules';

describe('normalizeConsoleRoutePath', () => {
  it('maps legacy seeded routes to current workspaces', () => {
    expect(normalizeConsoleRoutePath('/dashboard')).toBe('/pipelines');
    expect(normalizeConsoleRoutePath('/dittoe/dashboard')).toBe('/pipelines');
    expect(normalizeConsoleRoutePath('/model/models')).toBe('/projects');
    expect(normalizeConsoleRoutePath('/foundry/plugins')).toBe('/foundry');
    expect(normalizeConsoleRoutePath('/perch/dashboard')).toBe(
      '/analyze?view=dashboard'
    );
  });

  it('preserves current routes and legacy route fragments', () => {
    expect(normalizeConsoleRoutePath('/security/users')).toBe(
      '/security/users'
    );
    expect(normalizeConsoleRoutePath('/model/models#schema')).toBe(
      '/projects#schema'
    );
  });
});

describe('database-authored Console navigation', () => {
  it('sorts exclusively by database menu order', () => {
    const items = [
      { id: 'security', name: 'Security', menu_order: 40 },
      { id: 'projects', name: 'Projects', menu_order: 10 },
      { id: 'foundry', name: 'Foundry', menu_order: 20 },
    ];

    expect(
      items.sort(compareConsoleNavigationItems).map((item) => item.id)
    ).toEqual(['projects', 'foundry', 'security']);
  });

  it('uses name and id as deterministic tie breakers', () => {
    const items = [
      { id: '2', name: 'Foundry', menu_order: 20 },
      { id: '1', name: 'Foundry', menu_order: 20 },
      { id: '3', name: 'Connections', menu_order: 20 },
    ];

    expect(
      items.sort(compareConsoleNavigationItems).map((item) => item.id)
    ).toEqual(['3', '1', '2']);
  });
});

describe('project-scoped Console features', () => {
  it('keeps project-owned features in the primary navigation', () => {
    expect(
      isConsoleZoneObjectVisibleInPrimaryNavigation({
        id: 1,
        name: 'Pipelines',
        embedded_path: 'pipelines',
      })
    ).toBe(true);
    expect(
      isConsoleZoneObjectVisibleInPrimaryNavigation({
        id: 2,
        name: 'Security',
        embedded_path: 'security',
      })
    ).toBe(true);
  });

  it('recognizes aliases for project-owned legacy routes', () => {
    expect(isProjectScopedConsolePath('connections')).toBe(true);
    expect(isProjectScopedConsolePath('event-manager')).toBe(true);
    expect(isProjectScopedConsolePath('dittoe')).toBe(true);
    expect(isProjectScopedConsolePath('perch')).toBe(true);
    expect(isProjectScopedConsolePath('security')).toBe(false);
    expect(isProjectScopedConsolePath('projects')).toBe(false);
  });

  it('keeps Projects visible as the active-project switcher', () => {
    expect(
      isConsoleZoneObjectVisibleInPrimaryNavigation({
        id: 3,
        name: 'Projects',
        embedded_path: 'projects',
      })
    ).toBe(true);
  });
});
