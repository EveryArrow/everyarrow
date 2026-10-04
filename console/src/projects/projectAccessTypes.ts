export interface ProjectRoleAssignment {
  assignment_id: string;
  project_id: string;
  customer_id: string;
  principal_id: string;
  principal_display_name: string;
  principal_email?: string | null;
  role_id: string;
  role_name: string;
  built_in_role_key?: string | null;
  template_key?: string | null;
  scope_kind: 'PROJECT';
  created_at: string;
  updated_at: string;
  is_active_row: boolean;
}

export interface ProjectCredentialMetadata {
  credential_id: string;
  credential_type: 'api_key';
  credential_provider?: string | null;
  name: string;
  key_prefix?: string | null;
  created_at: string;
  updated_at: string;
  expires_at?: string | null;
  is_active_row: boolean;
}

export interface ProjectAccessPrincipal {
  principal_id: string;
  principal_type: string;
  display_name: string;
  email?: string | null;
  job_title?: string | null;
  is_human: boolean;
  is_internal: boolean;
  credentials: ProjectCredentialMetadata[];
}

export interface ProjectAccessRole {
  role_id: string;
  role_name: string;
  role_description?: string | null;
  role_scope?: string | null;
  role_origin?: string | null;
  built_in_role_key?: string | null;
  template_key?: string | null;
  template_display_name?: string | null;
  assignable: boolean;
}

export interface ProjectSecurityProjection {
  project_id: string;
  customer_id: string;
  project_status: 'ACTIVE' | 'ARCHIVED';
  assignments: ProjectRoleAssignment[];
  principals: ProjectAccessPrincipal[];
  roles: ProjectAccessRole[];
}

export interface IssuedProjectCredential {
  credentialId: string;
  principalId: string;
  name: string;
  keyPrefix?: string;
  secret: string;
}

export type CredentialIssuanceState =
  | { phase: 'hidden' }
  | { phase: 'revealed'; credential: IssuedProjectCredential };
