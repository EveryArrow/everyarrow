import { z } from 'zod';
import { sendQuery, sendEvent } from '../hooks/useBackend';

const snapshotSchema = z.object({
  id: z.string().uuid(),
  consoleId: z.string().uuid(),
  revision: z.string().regex(/^[a-f0-9]{32}$/),
  name: z.string(),
  description: z.string().nullable().default(null),
  icon: z.string().nullable().default(null),
  order: z.number().int().nullable().default(null),
  protected: z.boolean().nullable().default(null),
  requirements: z
    .array(
      z.object({
        capability_key: z.string().nullable().default(null),
        is_required: z.boolean().nullable().default(null),
        is_active_row: z.boolean().nullable().default(null),
      })
    )
    .max(100),
  catalog: z
    .array(
      z.object({
        id: z.string().uuid(),
        name: z.string().min(1),
        scope: z.string().nullable().default(null),
      })
    )
    .max(500),
});
export type ZoneAccessSnapshot = z.infer<typeof snapshotSchema>;
export type ZoneAccessChanges = {
  name: string;
  description: string | null;
  ui_icon: string | null;
  menu_order: number | null;
  revision: string;
  protectionMode: 'preserve' | 'public' | 'authenticated' | 'capability';
  capabilityIds: string[];
};
const creationOptionsSchema = z.object({
  consoleId: z.string().uuid(),
  zones: z
    .array(
      z.object({
        id: z.string().uuid(),
        name: z.string().nullable().default(null),
        kind: z.enum(['NAV_LEVEL_1', 'NAV_LEVEL_2', 'TOOLBAR']),
      })
    )
    .max(100),
  items: z
    .array(
      z.object({
        id: z.string().uuid(),
        name: z.string(),
        zoneId: z.string().uuid(),
        zoneKind: z.enum(['NAV_LEVEL_1', 'NAV_LEVEL_2', 'TOOLBAR']),
        kind: z.string().nullable().default(null),
        parentId: z.string().uuid().nullable().default(null),
      })
    )
    .max(500),
  catalog: snapshotSchema.shape.catalog,
});
export type ZoneCreationOptions = z.infer<typeof creationOptionsSchema>;
export async function loadZoneCreationOptions(
  consoleId: string,
  controller: AbortController
) {
  const result = creationOptionsSchema.parse(
    await sendQuery(controller, {
      type: 'get_console_zone_creation_options',
      params: { console_id: consoleId },
    })
  );
  if (
    result.consoleId !== consoleId ||
    result.items.some(
      (item) =>
        !result.zones.some(
          (zone) => zone.id === item.zoneId && zone.kind === item.zoneKind
        )
    )
  )
    throw new Error('Console authoring returned inconsistent scope.');
  return result;
}
export async function createZoneItem(
  consoleId: string,
  changes: ZoneAccessChanges & {
    source_item_id: string;
    console_zone_id: string;
    parent_id: string | null;
  }
) {
  const value: unknown = await sendEvent(new AbortController(), {
    type: 'create_console_zone_item',
    params: { console_id: consoleId, ...changes },
  });
  const identity = z.object({ id: z.string().uuid() }).parse(value);
  return parseZoneAccess(value, identity.id, consoleId);
}
export function parseZoneAccess(
  value: unknown,
  id: string,
  consoleId: string
): ZoneAccessSnapshot {
  const result = snapshotSchema.safeParse(value);
  if (
    !result.success ||
    result.data.id !== id ||
    result.data.consoleId !== consoleId ||
    new Set(result.data.catalog.map((c) => c.id)).size !==
      result.data.catalog.length
  )
    throw new Error('Console item editor returned an invalid response.');
  return result.data;
}
export async function loadZoneAccess(
  id: string,
  consoleId: string,
  controller: AbortController
) {
  return parseZoneAccess(
    await sendQuery(controller, {
      type: 'get_console_zone_item_access',
      params: { id, console_id: consoleId },
    }),
    id,
    consoleId
  );
}
export async function saveZoneAccess(
  id: string,
  consoleId: string,
  changes: ZoneAccessChanges
) {
  return parseZoneAccess(
    await sendEvent(new AbortController(), {
      type: 'update_console_navigation_item',
      params: { id, console_id: consoleId, ...changes },
    }),
    id,
    consoleId
  );
}
