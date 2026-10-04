import { beforeEach, describe, expect, it, vi } from 'vitest';
import { sendEvent, sendQuery } from '../hooks/useBackend';
import {
  assignProjectRole,
  eligibleProjectRoles,
  hideIssuedCredential,
  issueProjectPrincipalCredential,
  loadProjectSecurity,
  projectSecurityProjectionFromResponse,
  revealIssuedCredential,
  revokeProjectRole,
} from './projectAccessService';

vi.mock('../hooks/useBackend', () => ({
  sendEvent: vi.fn(),
  sendQuery: vi.fn(),
}));

const projectionResponse = () => ({
  data: {
    project_id: 'project-1',
    customer_id: 'customer-1',
    project_status: 'ACTIVE',
    assignments: [
      {
        assignment_id: 'assignment-1',
        project_id: 'project-1',
        customer_id: 'customer-1',
        principal_id: 'principal-1',
        principal_display_name: 'Andy',
        role_id: 'role-1',
        role_name: 'Operator',
        scope_kind: 'PROJECT',
        created_at: '2026-08-04T00:00:00Z',
        updated_at: '2026-08-04T00:00:00Z',
        is_active_row: true,
      },
    ],
    principals: [
      {
        principal_id: 'principal-1',
        principal_type: 'USER',
        display_name: 'Andy',
        email: 'andy@example.com',
        credentials: [
          {
            credential_id: 'credential-1',
            credential_type: 'api_key',
            name: 'Console',
            key_prefix: 'ea_live',
            key_hash: 'must-not-escape',
            credential_subject: 'must-not-escape',
            created_at: '2026-08-04T00:00:00Z',
            updated_at: '2026-08-04T00:00:00Z',
            is_active_row: true,
          },
          {
            credential_id: 'credential-2',
            credential_type: 'password',
            name: 'Password',
            is_active_row: true,
          },
        ],
      },
    ],
    roles: [
      { role_id: 'role-1', role_name: 'Operator', assignable: true },
      { role_id: 'role-2', role_name: 'Reviewer', assignable: true },
      {
        role_id: 'role-admin',
        role_name: 'EveryArrow Admin',
        template_key: 'EVERYARROW_ADMIN',
        assignable: true,
      },
      { role_id: 'role-locked', role_name: 'Locked', assignable: false },
    ],
  },
});

describe('project Access service', () => {
  beforeEach(() => vi.clearAllMocks());

  it('uses canonical identifiers without sending customer scope', async () => {
    vi.mocked(sendQuery).mockResolvedValue(projectionResponse());
    vi.mocked(sendEvent).mockResolvedValue({ data: { status: 'success' } });

    await loadProjectSecurity('project-1');
    await assignProjectRole('project-1', 'principal-1', 'role-2');
    await revokeProjectRole('project-1', 'assignment-1');

    expect(sendQuery).toHaveBeenCalledWith(null, {
      type: 'get_project_security',
      params: { project_id: 'project-1' },
    });
    expect(sendEvent).toHaveBeenNthCalledWith(1, expect.any(AbortController), {
      type: 'create_project_role_assignment',
      params: {
        project_id: 'project-1',
        principal_id: 'principal-1',
        role_id: 'role-2',
      },
    });
    expect(sendEvent).toHaveBeenNthCalledWith(2, expect.any(AbortController), {
      type: 'revoke_project_role_assignment',
      params: { project_id: 'project-1', assignment_id: 'assignment-1' },
    });
  });

  it('filters ineligible and duplicate roles', () => {
    const projection = projectSecurityProjectionFromResponse(
      projectionResponse(),
      'project-1'
    );
    expect(eligibleProjectRoles(projection, 'principal-1')).toEqual([
      expect.objectContaining({ role_id: 'role-2' }),
    ]);
  });

  it('rejects cross-customer or cross-project errors visibly', () => {
    expect(() =>
      projectSecurityProjectionFromResponse(
        {
          data: {
            status: 'error',
            message: 'Project was not found for customer',
          },
        },
        'project-1'
      )
    ).toThrow('Project was not found for customer');
    expect(() =>
      projectSecurityProjectionFromResponse(
        {
          ...projectionResponse(),
          data: { ...projectionResponse().data, project_id: 'project-2' },
        },
        'project-1'
      )
    ).toThrow('outside the requested project scope');
  });

  it('exposes only active API-key lifecycle metadata', () => {
    const projection = projectSecurityProjectionFromResponse(
      projectionResponse(),
      'project-1'
    );
    expect(projection.principals[0].credentials).toEqual([
      {
        credential_id: 'credential-1',
        credential_type: 'api_key',
        credential_provider: null,
        name: 'Console',
        key_prefix: 'ea_live',
        created_at: '2026-08-04T00:00:00Z',
        updated_at: '2026-08-04T00:00:00Z',
        expires_at: null,
        is_active_row: true,
      },
    ]);
    expect(JSON.stringify(projection)).not.toContain('must-not-escape');
  });

  it('keeps a newly issued secret only in the one-time issuance state', async () => {
    vi.mocked(sendEvent).mockResolvedValue({
      data: {
        status: 'success',
        id: 'credential-2',
        principal_id: 'principal-1',
        name: 'Project key',
        key_prefix: 'ea_test',
        key: 'one-time-secret',
      },
    });

    const issued = await issueProjectPrincipalCredential(
      'project-1',
      'principal-1',
      'Project key'
    );
    expect(sendEvent).toHaveBeenCalledWith(expect.any(AbortController), {
      type: 'api_key_create',
      params: {
        principal_id: 'principal-1',
        name: 'Project key',
        source_reference: 'everyarrow:project:project-1',
      },
    });
    expect(revealIssuedCredential(issued)).toEqual({
      phase: 'revealed',
      credential: expect.objectContaining({ secret: 'one-time-secret' }),
    });
    expect(hideIssuedCredential()).toEqual({ phase: 'hidden' });
  });
});
