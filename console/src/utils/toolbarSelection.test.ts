import { expect, it } from 'vitest';
import { getToolbarItems } from './index';
import { ZONE_TYPES } from '../enums/ZoneTypes';
import type { ConsoleZoneModel } from '../models/ConsoleZoneModel';

it('inherits group toolbar items without exposing sibling actions', () => {
  const zones = [
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_1,
      console_zone_objects: [{ id: 'root', embedded_path: 'platform' }],
    },
    {
      zone_type_id: ZONE_TYPES.ZONE_NAV_2,
      console_zone_objects: [
        { id: 'monitoring', parent_id: 'root' },
        {
          id: 'executions',
          parent_id: 'monitoring',
          embedded_path: 'executions',
        },
        { id: 'logs', parent_id: 'monitoring', embedded_path: 'logs' },
      ],
    },
    {
      zone_type_id: ZONE_TYPES.ZONE_TOOLBAR,
      console_zone_objects: [
        { id: 'filters', parent_id: 'monitoring' },
        { id: 'execution-action', parent_id: 'executions' },
        { id: 'logs-action', parent_id: 'logs' },
      ],
    },
  ] as ConsoleZoneModel[];
  expect(
    getToolbarItems(zones, 'platform', 'executions', {})?.map((item) => item.id)
  ).toEqual(['filters', 'execution-action']);
});

it.each(['users', 'roles', 'api-keys', 'applications'])(
  'keeps %s toolbar actions when they share their screen route',
  (screen) => {
    const zones = [
      {
        zone_type_id: ZONE_TYPES.ZONE_NAV_1,
        console_zone_objects: [
          { id: 'security', embedded_path: 'security' },
          { id: 'other-module', embedded_path: 'other' },
        ],
      },
      {
        zone_type_id: ZONE_TYPES.ZONE_NAV_2,
        console_zone_objects: [
          { id: 'screen', parent_id: 'security', embedded_path: screen },
          {
            id: 'other-screen',
            parent_id: 'other-module',
            embedded_path: screen,
          },
        ],
      },
      {
        zone_type_id: ZONE_TYPES.ZONE_TOOLBAR,
        console_zone_objects: [
          {
            id: 'insert',
            parent_id: 'screen',
            embedded_path: screen,
            template_type: 3,
          },
          {
            id: 'edit',
            parent_id: 'screen',
            embedded_path: screen,
            template_type: 3,
          },
          {
            id: 'delete',
            parent_id: 'screen',
            embedded_path: screen,
            template_type: 3,
          },
          {
            id: 'module-action',
            parent_id: 'security',
            embedded_path: 'security',
          },
          {
            id: 'other-action',
            parent_id: 'other-screen',
            embedded_path: screen,
          },
          { id: 'global', parent_id: null },
        ],
      },
    ] as ConsoleZoneModel[];
    expect(
      getToolbarItems(zones, 'security', screen, {})?.map((item) => item.id)
    ).toEqual(['insert', 'edit', 'delete', 'module-action', 'global']);
    expect(
      getToolbarItems(zones, 'other', screen, {})?.map((item) => item.id)
    ).toEqual(['other-action', 'global']);
  }
);
