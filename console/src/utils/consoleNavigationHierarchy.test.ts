import { afterEach, expect, it, vi } from 'vitest';
import type { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';
import {
  buildConsoleNavigation,
  firstNavigationLeaf,
  findNavigationRoute,
  isLocalConsoleRoute,
  mergeConsoleRouteQuery,
  navigationAncestors,
} from './consoleNavigation';

afterEach(() => vi.unstubAllEnvs());

const items: ConsoleZoneObjectModel[] = [
  { id: 'platform', target_kind: 'NAVIGATION_GROUP', route_path: '/platform' },
  {
    id: 'monitoring',
    parent_id: 'platform',
    target_kind: 'NAVIGATION_GROUP',
    menu_order: 10,
  },
  {
    id: 'administration',
    parent_id: 'platform',
    target_kind: 'NAVIGATION_GROUP',
    menu_order: 20,
  },
  { id: 'tools', parent_id: 'administration', target_kind: 'NAVIGATION_GROUP' },
  {
    id: 'logs',
    parent_id: 'monitoring',
    menu_order: 20,
    route_path: '/platform/logs',
  },
  {
    id: 'executions',
    parent_id: 'monitoring',
    menu_order: 10,
    route_path: '/platform/executions',
  },
  {
    id: 'export',
    parent_id: 'tools',
    route_path: '/platform/export',
    component_key_name: 'coming-soon',
  },
];

it('preserves descendants when Monitoring becomes a root and Platform becomes Admin', () => {
  const updated = items.map(item => item.id === 'monitoring'
    ? { ...item, parent_id: null, route_path: '/monitoring' }
    : item.id === 'platform' ? { ...item, name: 'Admin', route_path: '/admin' }
      : item.id === 'executions' ? { ...item, route_path: '/monitoring/executions', route_aliases: ['/platform/executions'] }
        : item);
  expect(firstNavigationLeaf(buildConsoleNavigation(updated, 'monitoring'))?.id).toBe('executions');
  expect(firstNavigationLeaf(buildConsoleNavigation(updated, 'platform'))?.id).toBe('export');
  expect(navigationAncestors(updated, updated.find(item => item.id === 'executions')!).map(item => item.id))
    .toEqual(['executions', 'monitoring']);
  expect(findNavigationRoute(updated, '/platform/executions', '')?.route_path).toBe('/monitoring/executions');
});

it('orders nested metadata groups and finds the first permitted leaf', () => {
  const tree = buildConsoleNavigation(items, 'platform');
  expect(tree.map((node) => node.item.id)).toEqual([
    'monitoring',
    'administration',
  ]);
  expect(tree[0]?.children.map((node) => node.item.id)).toEqual([
    'executions',
    'logs',
  ]);
  expect(tree[1]?.children[0]?.children[0]?.item.id).toBe('export');
  expect(firstNavigationLeaf(tree)?.id).toBe('executions');
  expect(navigationAncestors(items, items[6]!).map((item) => item.id)).toEqual([
    'export',
    'tools',
    'administration',
    'platform',
  ]);
});

it('removes empty, denied, internal-only and orphan groups', () => {
  vi.stubEnv('VITE_EVENT_MANAGER_SURFACE', 'everyarrow-public');
  const tree = buildConsoleNavigation(
    [
      { id: 'empty', parent_id: 'platform', target_kind: 'NAVIGATION_GROUP' },
      {
        id: 'denied',
        parent_id: 'platform',
        target_kind: 'NAVIGATION_GROUP',
        authorization_audit: {
          mode: 'enforced',
          enforced: true,
          allowed: false,
          required_count: 1,
        },
      },
      { id: 'denied-child', parent_id: 'denied' },
      {
        id: 'internal',
        parent_id: 'platform',
        surfaces: ['everyarrow-internal'],
      },
      { id: 'orphan', parent_id: 'absent' },
    ],
    'platform'
  );
  expect(tree).toEqual([]);
});

it('does not recurse through cyclic metadata', () => {
  const cycle: ConsoleZoneObjectModel[] = [
    { id: 'a', parent_id: 'b', target_kind: 'NAVIGATION_GROUP' },
    { id: 'b', parent_id: 'a', target_kind: 'NAVIGATION_GROUP' },
  ];
  expect(buildConsoleNavigation(cycle, 'a')).toEqual([]);
  expect(navigationAncestors(cycle, cycle[0]!).map((item) => item.id)).toEqual([
    'a',
    'b',
  ]);
});

it('resolves metadata-owned historical queries before the bare parent alias', () => {
  const routes: ConsoleZoneObjectModel[] = [
    { id: 'monitoring', route_aliases: ['/analyze'] },
    {
      id: 'logs',
      route_aliases: ['/analyze?view=job-data', '/perch/logs'],
      route_path: '/platform/logs',
    },
  ];
  expect(
    findNavigationRoute(routes, '/analyze', '?view=job-data&project_id=p')?.id
  ).toBe('logs');
  expect(findNavigationRoute(routes, '/perch/logs', '')?.id).toBe('logs');
  expect(
    mergeConsoleRouteQuery('/platform/logs', '?project_id=p&execution_id=e')
  ).toBe('/platform/logs?project_id=p&execution_id=e');
});

it.each([
  'https://outside.test/',
  '//outside.test/',
  '/\\outside.test/',
  '/\n/host',
])('rejects unsafe route %s', (route) => {
  expect(isLocalConsoleRoute(route)).toBe(false);
});
