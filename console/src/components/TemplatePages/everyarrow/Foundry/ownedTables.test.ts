import { expect, it } from 'vitest';
import { ownedTablesForConnection } from './ownedTables';
import type { FoundrySurfaceSummary } from '../../../../hooks/useFoundryConsole';
it('matches the selected connection and preserves qualified table identity', () => {
  const surface: FoundrySurfaceSummary = { surface_id: 's', project_id: 'p', surface_name: 'Sales',
    customer_server_id: 1, status: 'ready', status_detail: null, schema_name: 'public',
    selected_tables: ['items', 'other.items'], server_name: null, server_type: 'Database',
    endpoint_count: 0, created_at: '', updated_at: '' };
  expect(ownedTablesForConnection([surface], 1)).toEqual({ 'public.items': 'Sales', 'other.items': 'Sales' });
  expect(ownedTablesForConnection([surface], 2)).toEqual({});
  expect(ownedTablesForConnection([surface], null)).toEqual({});
});
