import { extractCreatedKey } from '../hooks/apiKeyResponses';
import { sendEvent, sendQuery } from '../hooks/useBackend';
import { unwrapResponse } from '../utils/unwrapResponse';
import type {
  CredentialIssuanceState,
  IssuedProjectCredential,
  ProjectAccessPrincipal,
  ProjectAccessRole,
  ProjectCredentialMetadata,
  ProjectRoleAssignment,
  ProjectSecurityProjection,
} from './projectAccessTypes';

export const PROJECT_ACCESS_SERVICES = {
  projection: 'get_project_security',
  assign: 'create_project_role_assignment',
  revokeAssignment: 'revoke_project_role_assignment',
  createCredential: 'api_key_create',
  revokeCredential: 'api_key_delete',
} as const;

const asRecord = (value: unknown): Record<string, unknown> | null =>
  value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;

const errorMessage = (value: unknown): string | null => {
  const record = asRecord(value);
  if (!record) return null;
  if (record.status === 'error' || record.success === false || record.error) {
    if (typeof record.message === 'string' && record.message.trim()) {
      return record.message.trim();
    }
    if (typeof record.error === 'string' && record.error.trim()) {
      return record.error.trim();
    }
    return 'Project access request failed.';
  }
  return errorMessage(record.body) || errorMessage(record.data);
};

const requireSuccess = (response: unknown): unknown => {
  const message = errorMessage(response);
  if (message) throw new Error(message);
  return unwrapResponse(response);
};

const text = (record: Record<string, unknown>, key: string): string =>
  typeof record[key] === 'string' ? (record[key] as string) : '';

const optionalText = (
  record: Record<string, unknown>,
  key: string
): string | null =>
  typeof record[key] === 'string' && record[key]
    ? (record[key] as string)
    : null;

const activeApiKeyMetadata = (value: unknown): ProjectCredentialMetadata[] =>
  (Array.isArray(value) ? value : []).flatMap((candidate) => {
    const record = asRecord(candidate);
    if (
      !record ||
      record.credential_type !== 'api_key' ||
      record.is_active_row !== true ||
      !text(record, 'credential_id')
    ) {
      return [];
    }
    return [
      {
        credential_id: text(record, 'credential_id'),
        credential_type: 'api_key' as const,
        credential_provider: optionalText(record, 'credential_provider'),
        name: text(record, 'name') || 'API Key',
        key_prefix: optionalText(record, 'key_prefix'),
        created_at: text(record, 'created_at'),
        updated_at: text(record, 'updated_at'),
        expires_at: optionalText(record, 'expires_at'),
        is_active_row: true,
      },
    ];
  });

const sanitizePrincipal = (
  candidate: unknown
): ProjectAccessPrincipal | null => {
  const record = asRecord(candidate);
  if (!record || !text(record, 'principal_id')) return null;
  return {
    principal_id: text(record, 'principal_id'),
    principal_type: text(record, 'principal_type'),
    display_name: text(record, 'display_name') || text(record, 'email'),
    email: optionalText(record, 'email'),
    job_title: optionalText(record, 'job_title'),
    is_human: record.is_human === true,
    is_internal: record.is_internal === true,
    credentials: activeApiKeyMetadata(record.credentials),
  };
};

const sanitizeRole = (candidate: unknown): ProjectAccessRole | null => {
  const record = asRecord(candidate);
  if (!record || !text(record, 'role_id')) return null;
  return {
    role_id: text(record, 'role_id'),
    role_name: text(record, 'role_name'),
    role_description: optionalText(record, 'role_description'),
    role_scope: optionalText(record, 'role_scope'),
    role_origin: optionalText(record, 'role_origin'),
    built_in_role_key: optionalText(record, 'built_in_role_key'),
    template_key: optionalText(record, 'template_key'),
    template_display_name: optionalText(record, 'template_display_name'),
    assignable: record.assignable === true,
  };
};

const sanitizeAssignment = (
  candidate: unknown,
  projectId: string
): ProjectRoleAssignment | null => {
  const record = asRecord(candidate);
  if (
    !record ||
    text(record, 'project_id') !== projectId ||
    record.scope_kind !== 'PROJECT' ||
    record.is_active_row !== true ||
    !text(record, 'assignment_id')
  ) {
    return null;
  }
  return {
    assignment_id: text(record, 'assignment_id'),
    project_id: projectId,
    customer_id: text(record, 'customer_id'),
    principal_id: text(record, 'principal_id'),
    principal_display_name: text(record, 'principal_display_name'),
    principal_email: optionalText(record, 'principal_email'),
    role_id: text(record, 'role_id'),
    role_name: text(record, 'role_name'),
    built_in_role_key: optionalText(record, 'built_in_role_key'),
    template_key: optionalText(record, 'template_key'),
    scope_kind: 'PROJECT',
    created_at: text(record, 'created_at'),
    updated_at: text(record, 'updated_at'),
    is_active_row: true,
  };
};

export const projectSecurityProjectionFromResponse = (
  response: unknown,
  projectId: string
): ProjectSecurityProjection => {
  const value = requireSuccess(response);
  const record = asRecord(value);
  if (!record || text(record, 'project_id') !== projectId) {
    throw new Error(
      'Project Security returned data outside the requested project scope.'
    );
  }
  const principals = (Array.isArray(record.principals) ? record.principals : [])
    .map(sanitizePrincipal)
    .filter((item): item is ProjectAccessPrincipal => item !== null);
  const roles = (Array.isArray(record.roles) ? record.roles : [])
    .map(sanitizeRole)
    .filter((item): item is ProjectAccessRole => item !== null);
  const assignments = (
    Array.isArray(record.assignments) ? record.assignments : []
  )
    .map((item) => sanitizeAssignment(item, projectId))
    .filter((item): item is ProjectRoleAssignment => item !== null);

  return {
    project_id: projectId,
    customer_id: text(record, 'customer_id'),
    project_status:
      record.project_status === 'ARCHIVED' ? 'ARCHIVED' : 'ACTIVE',
    assignments,
    principals,
    roles,
  };
};

export const hasActiveProjectRole = (
  assignments: ProjectRoleAssignment[],
  principalId: string,
  roleId: string
): boolean =>
  assignments.some(
    (assignment) =>
      assignment.is_active_row &&
      assignment.principal_id === principalId &&
      assignment.role_id === roleId
  );

export const eligibleProjectRoles = (
  projection: ProjectSecurityProjection,
  principalId: string
): ProjectAccessRole[] =>
  projection.roles.filter(
    (role) =>
      role.assignable &&
      role.template_key !== 'EVERYARROW_ADMIN' &&
      role.built_in_role_key !== 'EVERYARROW_ADMIN' &&
      !hasActiveProjectRole(projection.assignments, principalId, role.role_id)
  );

export const loadProjectSecurity = async (
  projectId: string
): Promise<ProjectSecurityProjection> =>
  projectSecurityProjectionFromResponse(
    await sendQuery(null, {
      type: PROJECT_ACCESS_SERVICES.projection,
      params: { project_id: projectId },
    }),
    projectId
  );

export const assignProjectRole = async (
  projectId: string,
  principalId: string,
  roleId: string
): Promise<void> => {
  requireSuccess(
    await sendEvent(new AbortController(), {
      type: PROJECT_ACCESS_SERVICES.assign,
      params: {
        project_id: projectId,
        principal_id: principalId,
        role_id: roleId,
      },
    })
  );
};

export const revokeProjectRole = async (
  projectId: string,
  assignmentId: string
): Promise<void> => {
  requireSuccess(
    await sendEvent(new AbortController(), {
      type: PROJECT_ACCESS_SERVICES.revokeAssignment,
      params: { project_id: projectId, assignment_id: assignmentId },
    })
  );
};

export const issueProjectPrincipalCredential = async (
  projectId: string,
  principalId: string,
  name: string
): Promise<IssuedProjectCredential> => {
  const response = await sendEvent(new AbortController(), {
    type: PROJECT_ACCESS_SERVICES.createCredential,
    params: {
      principal_id: principalId,
      name: name.trim(),
      source_reference: `everyarrow:project:${projectId}`,
    },
  });
  const value = requireSuccess(response);
  const record = asRecord(value);
  const secret = extractCreatedKey(response);
  if (!record || !secret) {
    throw new Error('Security did not return the one-time API key.');
  }
  if (text(record, 'principal_id') !== principalId) {
    throw new Error('Security returned a credential for another principal.');
  }
  return {
    credentialId: text(record, 'id'),
    principalId,
    name: text(record, 'name') || name.trim(),
    ...(optionalText(record, 'key_prefix')
      ? { keyPrefix: optionalText(record, 'key_prefix') as string }
      : {}),
    secret,
  };
};

export const revokeProjectPrincipalCredential = async (
  credentialId: string
): Promise<void> => {
  requireSuccess(
    await sendEvent(new AbortController(), {
      type: PROJECT_ACCESS_SERVICES.revokeCredential,
      params: { id: credentialId },
    })
  );
};

export const hideIssuedCredential = (): CredentialIssuanceState => ({
  phase: 'hidden',
});

export const revealIssuedCredential = (
  credential: IssuedProjectCredential
): CredentialIssuanceState => ({ phase: 'revealed', credential });
