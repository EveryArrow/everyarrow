import { Role, RoleTemplate } from '../models/everyarrow/Role';
import { sendEvent, sendQuery } from '../hooks/useBackend';

export type RoleDraft = {
  templateId: string;
  roleName: string;
  roleDescription: string;
};

export type RoleDraftErrors = Partial<Record<keyof RoleDraft, string>>;

export type RoleSelectionPolicy = {
  roleId: string;
  isMutable: boolean;
  isDeletable: boolean;
};

type ServiceErrorEnvelope = {
  status?: string;
  error?: string;
  message?: string;
};

export const emptyRoleDraft = (): RoleDraft => ({
  templateId: '',
  roleName: '',
  roleDescription: '',
});

export const roleId = (role: Role): string => role.role_id || role.id || '';

export const isRoleMutable = (role?: Role | null): boolean =>
  role?.is_mutable_in_ux === true && role.template_mutable_in_ux !== false;

export const roleSelectionPolicy = (
  role?: Role | null
): RoleSelectionPolicy | null => {
  if (!role || !roleId(role)) {
    return null;
  }

  const isMutable = isRoleMutable(role);
  return {
    roleId: roleId(role),
    isMutable,
    isDeletable: isMutable && role.is_system_role !== true,
  };
};

export const isSecurityRoleEditDisabled = (
  view: string,
  selection: RoleSelectionPolicy | null
): boolean => view === 'roles' && selection?.isMutable !== true;

export const isSecurityRoleDeleteDisabled = (
  view: string,
  selection: RoleSelectionPolicy | null
): boolean => view === 'roles' && selection?.isDeletable !== true;

export const eligibleRoleTemplates = (
  templates: RoleTemplate[],
  roles: Role[]
): RoleTemplate[] =>
  templates.filter((template) => {
    if (
      !template.is_active_row ||
      !template.ux_visible ||
      template.template_key === 'EVERYARROW_ADMIN'
    ) {
      return false;
    }

    if (template.max_active_assignments !== 1) {
      return true;
    }

    return !roles.some(
      (role) =>
        role.role_template_id === template.id ||
        role.built_in_role_key === template.template_key
    );
  });

export const validateRoleDraft = (
  draft: RoleDraft,
  template?: RoleTemplate
): RoleDraftErrors => {
  const errors: RoleDraftErrors = {};
  if (!template || !draft.templateId) {
    errors.templateId = 'Choose a role template.';
  }
  if (template?.mutable_in_ux && !draft.roleName.trim()) {
    errors.roleName = 'Enter a role name.';
  }
  if (draft.roleName.trim().length > 50) {
    errors.roleName = 'Role name must be 50 characters or fewer.';
  }
  if (draft.roleDescription.trim().length > 250) {
    errors.roleDescription = 'Description must be 250 characters or fewer.';
  }
  return errors;
};

export const createRoleParams = (
  draft: RoleDraft,
  template: RoleTemplate
): Record<string, string> => {
  const params: Record<string, string> = {
    role_template_id: template.id,
  };
  if (template.mutable_in_ux) {
    params.role_name = draft.roleName.trim();
    if (draft.roleDescription.trim()) {
      params.role_description = draft.roleDescription.trim();
    }
  }
  return params;
};

export const updateRoleParams = (
  role: Role,
  draft: RoleDraft
): Record<string, string> => ({
  role_id: roleId(role),
  role_name: draft.roleName.trim(),
  role_description: draft.roleDescription.trim(),
});

export const assertRoleServiceSucceeded = (response: unknown): void => {
  if (!response || typeof response !== 'object') {
    throw new Error('Role service returned an empty response.');
  }
  const envelope = response as ServiceErrorEnvelope;
  if (envelope.status?.toLowerCase() === 'error' || envelope.error) {
    throw new Error(
      envelope.message || envelope.error || 'Role request failed.'
    );
  }
};

export const getRoleTemplates = async (): Promise<RoleTemplate[]> => {
  const response = await sendQuery(null, {
    type: 'get_role_templates',
    params: {},
  });
  if (!Array.isArray(response)) {
    assertRoleServiceSucceeded(response);
    throw new Error('Role template service returned an invalid response.');
  }
  return response as RoleTemplate[];
};

export const createRole = async (
  draft: RoleDraft,
  template: RoleTemplate
): Promise<unknown> => {
  const response = await sendEvent(new AbortController(), {
    type: 'create_role',
    params: createRoleParams(draft, template),
  });
  assertRoleServiceSucceeded(response);
  return response;
};

export const updateRole = async (
  role: Role,
  draft: RoleDraft
): Promise<unknown> => {
  if (!isRoleMutable(role)) {
    throw new Error('This role is managed by EveryArrow and cannot be edited.');
  }
  const response = await sendEvent(new AbortController(), {
    type: 'update_role',
    params: updateRoleParams(role, draft),
  });
  assertRoleServiceSucceeded(response);
  return response;
};

export const deleteRole = async (role: Role): Promise<unknown> => {
  const policy = roleSelectionPolicy(role);
  if (!policy?.isDeletable) {
    throw new Error(
      'This role is managed by EveryArrow and cannot be deleted.'
    );
  }
  const response = await sendEvent(new AbortController(), {
    type: 'delete_role',
    params: { role_id: policy.roleId },
  });
  assertRoleServiceSucceeded(response);
  return response;
};

export const roleAccessSummary = (template: RoleTemplate): string => {
  const scope = template.scope
    .toLowerCase()
    .replace(/_/g, ' ')
    .replace(/^./, (value: string) => value.toUpperCase());
  return `${scope} scope. ${template.description || 'Access is defined by this template.'}`;
};
