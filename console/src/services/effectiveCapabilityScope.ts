import { z } from 'zod';
import type { EffectiveCapability } from './securityCapabilities';
export type EffectiveCapabilityScope = {
  consoleId: string;
  projectId: string | null;
};
const text = z.string().min(1);
const optional = z.string().nullable().default(null);
const grant = z.object({
  assignment_id: text,
  principal_id: text,
  role_id: text,
  role_name: text,
  role_capability_mapping_id: text,
  capability_id: text,
  capability_name: text,
  capability_namespace: z.string().nullable().default(null),
  source_secured_object_type_name: z.string().nullable().default(null),
  source_secured_item: z.string().nullable().default(null),
  customer_id: optional,
  console_id: optional,
  scope_kind: z.enum(['PLATFORM', 'GLOBAL', 'CUSTOMER', 'CONSOLE', 'PROJECT']),
  project_id: optional,
  capability_customer_id: optional,
  capability_console_id: optional,
  resource_namespace: optional,
  template_key: optional,
  mapping_source_secured_item: optional,
  capability_scope: optional,
  capability_description: optional,
});
const page = z.object({
  principalId: text,
  customerId: text,
  consoleId: text,
  projectId: text.nullable().default(null),
  evidence: z.literal('recorded-grants'),
  capabilities: z.array(grant).max(500),
});
export function parseEffectiveCapabilities(
  value: unknown,
  principalId: string,
  scope: EffectiveCapabilityScope
): EffectiveCapability[] {
  const result = page.safeParse(value);
  if (!result.success)
    throw new Error('Effective grants returned a malformed response.');
  const response = result.data;
  if (
    response.principalId !== principalId ||
    response.consoleId !== scope.consoleId ||
    response.projectId !== scope.projectId ||
    response.capabilities.some(
      (row) =>
        row.principal_id !== principalId ||
        (row.customer_id && row.customer_id !== response.customerId) ||
        (row.capability_customer_id &&
          row.capability_customer_id !== response.customerId) ||
        (row.console_id && row.console_id !== scope.consoleId) ||
        (row.capability_console_id &&
          row.capability_console_id !== scope.consoleId) ||
        (row.scope_kind === 'PROJECT'
          ? !scope.projectId || row.project_id !== scope.projectId
          : !!row.project_id)
    )
  )
    throw new Error(
      'Effective grants returned an inconsistent identity or scope.'
    );
  return response.capabilities;
}
export function recordedScope(
  scope?: string | null,
  customer?: string | null,
  consoleId?: string | null,
  project?: string | null
) {
  return [
    scope || 'Unresolved scope',
    customer && `customer ${customer}`,
    consoleId && `console ${consoleId}`,
    project && `project ${project}`,
  ]
    .filter(Boolean)
    .join(' · ');
}
