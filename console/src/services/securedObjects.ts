import { z } from 'zod';
import { sendQuery } from '../hooks/useBackend';

export const objectClasses = ['console-zone-item', 'registered-event'] as const;
export type SecuredObjectClass = (typeof objectClasses)[number];
export const protectionModes = [
  'public',
  'authenticated',
  'capability',
  'unresolved',
] as const;
export type ProtectionMode = (typeof protectionModes)[number];
export const protectionLabels: Record<ProtectionMode, string> = {
  public: 'Explicit public access',
  authenticated: 'Authenticated access',
  capability: 'Capability-controlled access',
  unresolved: 'Unresolved metadata',
};

const uuid = z.string().uuid();
const text = z.string().max(4096);
const objectSchema = z.object({
  id: text.min(1),
  identity: text.min(1),
  name: text.min(1),
  owner: text.min(1),
  scope: z.enum(['console', 'project']),
  projectId: uuid.nullable().default(null),
  active: z.boolean(),
  protectionMode: z.enum(protectionModes),
  protectionBasis: text,
  kind: text,
  scalarRequirement: text.nullable().default(null),
  editPath: z.literal('/security/applications').nullable().default(null),
  details: z.record(z.union([text, z.boolean(), z.null()])),
  requirements: z
    .array(
      z.object({
        key: text,
        required: z.boolean(),
        origin: z.enum(['zone-requirement', 'implicit-service-target']),
        catalogMatch: z.boolean(),
      })
    )
    .max(100),
  requirementsTruncated: z.boolean(),
  roleGrants: z
    .array(
      z.object({
        roleId: uuid,
        roleName: text.min(1),
        capabilityKey: text.min(1),
        scope: text,
        customerId: uuid.nullable().default(null),
        consoleId: uuid.nullable().default(null),
      })
    )
    .max(100),
  roleGrantsTruncated: z.boolean(),
});
const pageSchema = z.object({
  objectClass: z.enum(objectClasses),
  consoleId: uuid,
  customerId: uuid,
  projectId: uuid.nullable().default(null),
  offset: z.number().int().min(0).max(100000),
  limit: z.number().int().min(1).max(50),
  hasMore: z.boolean(),
  rows: z.array(objectSchema).max(50),
});
export type SecuredObject = z.infer<typeof objectSchema>;
export type SecuredObjectsPage = z.infer<typeof pageSchema>;
export type SecuredObjectsQuery = {
  objectClass: SecuredObjectClass;
  console_id: string;
  project_id: string | null;
  search: string;
  protection: ProtectionMode | 'all';
  offset: number;
  limit: number;
};

export const parseSecuredObjects = (
  value: unknown,
  query: SecuredObjectsQuery
): SecuredObjectsPage => {
  const parsed = pageSchema.safeParse(value);
  if (!parsed.success)
    throw new Error('Security inventory returned a malformed response.');
  const page = parsed.data;
  if (
    page.objectClass !== query.objectClass ||
    page.consoleId !== query.console_id ||
    page.projectId !== query.project_id ||
    page.offset !== query.offset ||
    page.limit !== query.limit ||
    page.rows.length > page.limit ||
    new Set(page.rows.map((row) => row.id)).size !== page.rows.length ||
    page.rows.some(
      (row) =>
        (row.scope === 'project' && !row.projectId) ||
        (query.project_id &&
          row.projectId &&
          row.projectId !== query.project_id) ||
        row.roleGrants.some(
          (grant) =>
            (grant.customerId && grant.customerId !== page.customerId) ||
            (grant.consoleId && grant.consoleId !== page.consoleId)
        )
    )
  ) {
    throw new Error(
      'Security inventory returned an inconsistent scope or page.'
    );
  }
  return page;
};

export const loadSecuredObjects = async (
  query: SecuredObjectsQuery,
  controller: AbortController
) => {
  const response: unknown = await sendQuery(controller, {
    type: 'get_secured_objects',
    params: query,
  });
  return parseSecuredObjects(response, query);
};
