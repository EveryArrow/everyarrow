import type { FoundrySurfaceSummary } from '../../../../hooks/useFoundryConsole';

export function ownedTablesForConnection(surfaces: FoundrySurfaceSummary[], serverId: number | null): Record<string, string> {
  const owners: Record<string, string> = {};
  if (serverId === null) return owners;
  for (const surface of surfaces) {
    if (surface.customer_server_id !== serverId) continue;
    for (const table of surface.selected_tables) {
      const key = table.includes('.') || !surface.schema_name ? table : `${surface.schema_name}.${table}`;
      owners[key] = surface.surface_name;
    }
  }
  return owners;
}
