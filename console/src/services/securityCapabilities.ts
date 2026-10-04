import { sendEvent, sendQuery } from '../hooks/useBackend';
import {
  parseEffectiveCapabilities,
  type EffectiveCapabilityScope,
} from './effectiveCapabilityScope';

export type CapabilitySurfaceKind =
  | 'sidebar'
  | 'toolbar'
  | 'navigation'
  | 'service_call'
  | 'other';

export type SecurityCapability = {
  id: string;
  console_id?: string | null;
  capability_name: string;
  capability_namespace: string;
  source_secured_object_type_name: string;
  source_secured_item: string;
  scope?: string | null;
  description?: string | null;
  surface_kind: CapabilitySurfaceKind;
};

export type CapabilityBundle = {
  id: string;
  console_id?: string | null;
  bundle_key: string;
  display_name: string;
  description?: string | null;
  capability_ids: string[];
};

export type CapabilityCatalog = {
  capabilities: SecurityCapability[];
  bundles: CapabilityBundle[];
};

export type RoleCapabilityRole = {
  id: string;
  name: string;
  description?: string | null;
  scope?: string | null;
  console_id?: string | null;
  customer_id?: string | null;
  is_system_role: boolean;
  is_mutable_in_ux: boolean;
  updated_at: string;
};

export type RoleCapabilitySelection = {
  role: RoleCapabilityRole;
  capability_ids: string[];
  bundle_keys: string[];
};

export type EffectiveCapability = {
  assignment_id: string;
  principal_id: string;
  role_id: string;
  customer_id?: string | null;
  console_id?: string | null;
  scope_kind?: string | null;
  resource_namespace?: string | null;
  role_name: string;
  template_key?: string | null;
  role_capability_mapping_id: string;
  capability_customer_id?: string | null;
  capability_console_id?: string | null;
  mapping_source_secured_item?: string | null;
  capability_id: string;
  capability_name: string;
  capability_namespace: string | null;
  source_secured_object_type_name: string | null;
  source_secured_item: string | null;
  capability_scope?: string | null;
  capability_description?: string | null;
  project_id?: string | null;
};

export type EffectiveCapabilityGroup = {
  capability: EffectiveCapability;
  grants: EffectiveCapability[];
};

type ServiceEnvelope = {
  status?: string;
  error?: string;
  message?: string;
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === 'object' && !Array.isArray(value);

const requireRecord = (
  response: unknown,
  serviceName: string
): Record<string, unknown> => {
  if (!isRecord(response)) {
    throw new Error(`${serviceName} returned an invalid response.`);
  }
  const envelope = response as ServiceEnvelope;
  if (envelope.status?.toLowerCase() === 'error' || envelope.error) {
    throw new Error(
      envelope.message || envelope.error || `${serviceName} failed.`
    );
  }
  return response;
};

const requireArray = <T>(
  record: Record<string, unknown>,
  field: string,
  serviceName: string
): T[] => {
  const value = record[field];
  if (!Array.isArray(value)) {
    throw new Error(`${serviceName} did not return ${field}.`);
  }
  return value as T[];
};

export const loadCapabilityCatalog = async (
  consoleId?: string | null,
  signal?: AbortController
): Promise<CapabilityCatalog> => {
  const response = await sendQuery(signal ?? null, {
    type: 'capability_catalog_select',
    params: consoleId ? { console_id: consoleId } : {},
  });
  const record = requireRecord(response, 'Capability catalog');
  return {
    capabilities: requireArray<SecurityCapability>(
      record,
      'capabilities',
      'Capability catalog'
    ),
    bundles: requireArray<CapabilityBundle>(
      record,
      'bundles',
      'Capability catalog'
    ),
  };
};

export const loadRoleCapabilitySelection = async (
  roleId: string,
  signal?: AbortController
): Promise<RoleCapabilitySelection> => {
  const response = await sendQuery(signal ?? null, {
    type: 'role_capability_select',
    params: { role_id: roleId },
  });
  const record = requireRecord(response, 'Role capability selection');
  if (!isRecord(record.role)) {
    throw new Error('Role capability selection did not return the role.');
  }
  return {
    role: record.role as unknown as RoleCapabilityRole,
    capability_ids: requireArray<string>(
      record,
      'capability_ids',
      'Role capability selection'
    ),
    bundle_keys: requireArray<string>(
      record,
      'bundle_keys',
      'Role capability selection'
    ),
  };
};

export const replaceRoleCapabilities = async (input: {
  roleId: string;
  expectedUpdatedAt: string;
  capabilityIds: string[];
  bundleKeys: string[];
}): Promise<RoleCapabilitySelection> => {
  const response = await sendEvent(new AbortController(), {
    type: 'role_capability_replace',
    params: {
      role_id: input.roleId,
      expected_updated_at: input.expectedUpdatedAt,
      capability_ids: input.capabilityIds,
      bundle_keys: input.bundleKeys,
    },
  });
  const record = requireRecord(response, 'Role capability replacement');
  if (!isRecord(record.role)) {
    throw new Error('Role capability replacement did not return the role.');
  }
  return {
    role: record.role as unknown as RoleCapabilityRole,
    capability_ids: requireArray<string>(
      record,
      'capability_ids',
      'Role capability replacement'
    ),
    bundle_keys: requireArray<string>(
      record,
      'bundle_keys',
      'Role capability replacement'
    ),
  };
};

export const loadPrincipalEffectiveCapabilities = async (
  principalId: string,
  signal: AbortController,
  scope: EffectiveCapabilityScope
): Promise<EffectiveCapability[]> => {
  const response = await sendQuery(signal ?? null, {
    type: 'principal_effective_capability_select',
    params: {
      principal_id: principalId,
      console_id: scope.consoleId,
      project_id: scope.projectId,
    },
  });
  return parseEffectiveCapabilities(
    requireRecord(response, 'Effective capability selection'),
    principalId,
    scope
  );
};

export type BundleSelectionState = 'none' | 'partial' | 'all';

export const getBundleSelectionState = (
  bundle: CapabilityBundle,
  selectedIds: ReadonlySet<string>
): BundleSelectionState => {
  const selectedCount = bundle.capability_ids.filter((id) =>
    selectedIds.has(id)
  ).length;
  if (selectedCount === 0) return 'none';
  if (selectedCount === bundle.capability_ids.length) return 'all';
  return 'partial';
};

export const isBundleSelected = (
  bundle: CapabilityBundle,
  selectedIds: ReadonlySet<string>
): boolean => getBundleSelectionState(bundle, selectedIds) === 'all';

export const toggleBundleCapabilities = (
  selectedIds: ReadonlySet<string>,
  bundle: CapabilityBundle,
  selected: boolean
): Set<string> => {
  const next = new Set(selectedIds);
  bundle.capability_ids.forEach((id) => {
    if (selected) next.add(id);
    else next.delete(id);
  });
  return next;
};

export const groupEffectiveCapabilities = (
  capabilities: EffectiveCapability[]
): EffectiveCapabilityGroup[] => {
  const grouped = new Map<string, EffectiveCapability[]>();
  capabilities.forEach((capability) => {
    const grants = grouped.get(capability.capability_id) ?? [];
    const alreadyIncluded = grants.some(
      (grant) =>
        grant.assignment_id === capability.assignment_id &&
        grant.role_capability_mapping_id ===
          capability.role_capability_mapping_id &&
        grant.project_id === capability.project_id
    );
    if (!alreadyIncluded) grants.push(capability);
    grouped.set(capability.capability_id, grants);
  });
  return Array.from(grouped.values())
    .filter((grants) => grants.length > 0)
    .map((grants) => ({ capability: grants[0], grants }))
    .sort((left, right) =>
      left.capability.capability_name.localeCompare(
        right.capability.capability_name
      )
    );
};
