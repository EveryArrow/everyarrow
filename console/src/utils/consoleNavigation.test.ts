import { describe, expect, it } from 'vitest';

import { normalizeConsoleNavItem } from './index';
import { uniqueConsoleNavigationItems } from './consoleNavigation';

it('preserves separately authored items pointing to the same registered route', () => {
  const first = { id: 'first', embedded_path: 'projects', name: 'Projects' };
  const second = {
    id: 'second',
    embedded_path: 'projects',
    name: 'My workspace',
  };
  expect(uniqueConsoleNavigationItems([first, second, first])).toEqual([
    first,
    second,
  ]);
});

describe('normalizeConsoleNavItem', () => {
  it('preserves database-authored display metadata', () => {
    expect(
      normalizeConsoleNavItem({
        id: 'foundry',
        name: 'Custom API Builder',
        embedded_path: 'foundry',
        ui_icon: 'LuFactory',
        menu_order: 17,
      })
    ).toEqual({
      id: 'foundry',
      name: 'Custom API Builder',
      embedded_path: 'foundry',
      ui_icon: 'LuFactory',
      menu_order: 17,
    });
  });

  it('normalizes only legacy route aliases', () => {
    expect(
      normalizeConsoleNavItem({
        id: 'dittoe',
        name: 'DITTOE',
        embedded_path: 'dittoe',
      })
    ).toEqual({
      id: 'dittoe',
      name: 'DITTOE',
      embedded_path: 'pipelines',
    });
  });
});
