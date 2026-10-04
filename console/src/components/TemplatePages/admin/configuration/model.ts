import { z } from 'zod';

export const settingSchema = z.object({
  name: z.string(),
  category: z.string(),
  label: z.string(),
  description: z.string(),
  target: z.string(),
  activation: z.string(),
  owner: z.string(),
  type: z.enum(['text', 'integer', 'boolean', 'path', 'url', 'origins']),
  minimum: z.number().optional(),
  maximum: z.number().optional(),
  editable: z.boolean(),
  secret: z.boolean(),
  // The transport may omit null members; absence is not an empty-string override.
  savedValue: z.string().nullable().default(null),
  activeValue: z.string().nullable().default(null),
  source: z.string(),
  status: z.string(),
});
export const configurationSchema = z.object({
  revision: z.number().int().nonnegative(),
  loadedRevision: z.number().int(),
  managedLoadingEnabled: z.boolean(),
  rows: z.array(settingSchema),
});
export type Setting = z.infer<typeof settingSchema>;
export type Configuration = z.infer<typeof configurationSchema>;
export type Draft = Record<string, string | null>;
export const historySchema = z.object({
  rows: z.array(
    z.object({
      revision: z.number().int(),
      actor: z.string(),
      at: z.string(),
      changes: z.array(
        z.object({
          name: z.string(),
          previous: z.string().nullable().default(null),
          value: z.string().nullable().default(null),
        })
      ),
    })
  ),
});
export type HistoryEntry = z.infer<typeof historySchema>['rows'][number];
export const categories = [
  'Overview',
  'Platform',
  'DITTOE',
  'Console & Monitoring',
  'Security',
  'Tools',
] as const;

export function validateDraft(
  setting: Setting,
  value: string | null
): string | null {
  if (!setting.editable || setting.secret)
    return 'This setting is managed by its existing owner.';
  if (value === null) return null;
  if (value.length > 4096 || /[\r\n\0]/.test(value))
    return 'Use a single line of at most 4096 characters.';
  if (setting.type === 'integer') {
    const number = Number(value);
    if (!/^\d+$/.test(value) || !Number.isSafeInteger(number))
      return 'Enter a whole number.';
    if (
      (setting.minimum !== undefined && number < setting.minimum) ||
      (setting.maximum !== undefined && number > setting.maximum)
    )
      return `Use a number from ${setting.minimum ?? 0} to ${setting.maximum ?? 'the supported maximum'}.`;
  } else if (setting.type === 'boolean' && !['true', 'false'].includes(value))
    return 'Choose true or false.';
  else if (
    setting.type === 'path' &&
    value
      .split(',')
      .some(
        (path) =>
          !/^\/workspace(?:\/|$)/.test(path.trim()) ||
          path.includes('..') ||
          path.includes('\\')
      )
  )
    return 'Docker paths must stay under /workspace.';
  else if (['url', 'origins'].includes(setting.type)) {
    if (value === '' && setting.type === 'url') return null;
    try {
      for (const item of setting.type === 'origins'
        ? value.split(',')
        : [value]) {
        const url = new URL(item.trim());
        if (
          !['http:', 'https:', 'ws:', 'wss:'].includes(url.protocol) ||
          url.username ||
          url.password ||
          url.hash ||
          (setting.type === 'origins' && (url.pathname !== '/' || url.search))
        )
          return 'Use a supported URL without credentials; origins cannot include paths.';
      }
    } catch {
      return 'Enter a valid URL.';
    }
  } else if (setting.type === 'text' && !value.trim())
    return 'Enter a value or reset to the existing source.';
  return null;
}

export function proposedChanges(rows: readonly Setting[], draft: Draft) {
  return rows
    .filter(
      (row) =>
        Object.prototype.hasOwnProperty.call(draft, row.name) &&
        draft[row.name] !== row.savedValue
    )
    .map((row) => ({
      row,
      value: draft[row.name] ?? null,
      error: validateDraft(row, draft[row.name] ?? null),
    }));
}

/** Public fields only. The host applies this JSON through the existing Console config.js owner. */
export function consoleConfiguration(snapshot: Configuration): string {
  const values = Object.fromEntries(
    snapshot.rows
      .filter((row) => row.target === 'console' && !row.secret)
      .map((row) => [row.name, row.savedValue])
  );
  return JSON.stringify({ revision: snapshot.revision, values }, null, 2);
}
