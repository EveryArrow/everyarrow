import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Role, RoleTemplate } from '../models/everyarrow/Role';

const backend = vi.hoisted(() => ({
  sendEvent: vi.fn(),
  sendQuery: vi.fn(),
}));

vi.mock('../hooks/useBackend', () => backend);

import {
  assertRoleServiceSucceeded,
  createRole,
  createRoleParams,
  eligibleRoleTemplates,
  getRoleTemplates,
  isRoleMutable,
  roleSelectionPolicy,
  updateRole,
  validateRoleDraft,
} from './roleManagement';

const mutableTemplate: RoleTemplate = {
  id: 'template-editable',
  template_key: 'APP_ADMIN',
  display_name: 'Console Administrator',
  default_role_name: 'Console Administrator',
  scope: 'CONSOLE',
  description: 'Manage one console.',
  system_managed: true,
  ux_visible: true,
  assignable_in_ux: true,
  mutable_in_ux: true,
  max_active_assignments: null,
  is_active_row: true,
};

const immutableTemplate: RoleTemplate = {
  ...mutableTemplate,
  id: 'template-billing',
  template_key: 'BILLING_MANAGER',
  display_name: 'Billing Manager',
  default_role_name: 'Billing Manager',
  scope: 'CUSTOMER',
  description: 'Read execution-credit status and usage.',
  mutable_in_ux: false,
  max_active_assignments: 1,
};

const mutableRole: Role = {
  role_id: 'role-editable',
  role_name: 'Operations Admin',
  role_description: 'Current description',
  role_template_id: mutableTemplate.id,
  is_mutable_in_ux: true,
  template_mutable_in_ux: true,
  is_system_role: false,
};

const immutableRole: Role = {
  role_id: 'role-billing',
  role_name: 'Billing Manager',
  role_description: 'Managed billing role',
  role_template_id: immutableTemplate.id,
  built_in_role_key: immutableTemplate.template_key,
  is_mutable_in_ux: false,
  template_mutable_in_ux: false,
  is_system_role: true,
};

describe('role template and field policy', () => {
  beforeEach(() => {
    backend.sendEvent.mockReset();
    backend.sendQuery.mockReset();
  });

  it('loads only active visible templates and removes an existing singleton', () => {
    const hidden = { ...mutableTemplate, id: 'hidden', ux_visible: false };
    const inactive = {
      ...mutableTemplate,
      id: 'inactive',
      is_active_row: false,
    };

    expect(
      eligibleRoleTemplates(
        [mutableTemplate, immutableTemplate, hidden, inactive],
        [immutableRole]
      ).map((template) => template.template_key)
    ).toEqual(['APP_ADMIN']);
  });

  it('loads templates through the canonical service contract', async () => {
    backend.sendQuery.mockResolvedValue([mutableTemplate, immutableTemplate]);

    await expect(getRoleTemplates()).resolves.toEqual([
      mutableTemplate,
      immutableTemplate,
    ]);
    expect(backend.sendQuery).toHaveBeenCalledOnce();
    expect(backend.sendQuery).toHaveBeenCalledWith(null, {
      type: 'get_role_templates',
      params: {},
    });
  });

  it('requires a template and a name only for a mutable template', () => {
    expect(
      validateRoleDraft(
        { templateId: '', roleName: '', roleDescription: '' },
        undefined
      )
    ).toEqual({ templateId: 'Choose a role template.' });
    expect(
      validateRoleDraft(
        {
          templateId: mutableTemplate.id,
          roleName: '',
          roleDescription: '',
        },
        mutableTemplate
      )
    ).toEqual({ roleName: 'Enter a role name.' });
    expect(
      validateRoleDraft(
        {
          templateId: immutableTemplate.id,
          roleName: '',
          roleDescription: '',
        },
        immutableTemplate
      )
    ).toEqual({});
  });

  it('submits only operator-owned fields and never sends scope or server defaults', () => {
    expect(
      createRoleParams(
        {
          templateId: mutableTemplate.id,
          roleName: '  Data operator  ',
          roleDescription: '  Can operate data  ',
        },
        mutableTemplate
      )
    ).toEqual({
      role_template_id: mutableTemplate.id,
      role_name: 'Data operator',
      role_description: 'Can operate data',
    });

    expect(
      createRoleParams(
        {
          templateId: immutableTemplate.id,
          roleName: 'Caller override',
          roleDescription: 'Caller override',
        },
        immutableTemplate
      )
    ).toEqual({ role_template_id: immutableTemplate.id });
  });

  it('fails closed for immutable roles', async () => {
    expect(roleSelectionPolicy(mutableRole)).toEqual({
      roleId: mutableRole.role_id,
      isMutable: true,
      isDeletable: true,
    });
    expect(isRoleMutable(immutableRole)).toBe(false);
    expect(roleSelectionPolicy(immutableRole)).toEqual({
      roleId: immutableRole.role_id,
      isMutable: false,
      isDeletable: false,
    });

    await expect(
      updateRole(immutableRole, {
        templateId: immutableTemplate.id,
        roleName: 'Changed',
        roleDescription: 'Changed',
      })
    ).rejects.toThrow('managed by EveryArrow');
    expect(backend.sendEvent).not.toHaveBeenCalled();
  });

  it('treats backend rejection as a failed save and preserves its message', async () => {
    backend.sendEvent.mockResolvedValue({
      status: 'error',
      message: 'This customer already has a Billing Manager role',
    });

    await expect(
      createRole(
        {
          templateId: immutableTemplate.id,
          roleName: '',
          roleDescription: '',
        },
        immutableTemplate
      )
    ).rejects.toThrow('already has a Billing Manager role');
  });

  it('accepts confirmed create and edit responses', async () => {
    backend.sendEvent.mockResolvedValue({ role_id: 'created-role' });

    await expect(
      createRole(
        {
          templateId: mutableTemplate.id,
          roleName: 'Operator',
          roleDescription: '',
        },
        mutableTemplate
      )
    ).resolves.toEqual({ role_id: 'created-role' });
    await expect(
      updateRole(mutableRole, {
        templateId: mutableTemplate.id,
        roleName: 'Updated operator',
        roleDescription: 'Updated',
      })
    ).resolves.toEqual({ role_id: 'created-role' });
    expect(backend.sendEvent).toHaveBeenCalledTimes(2);
  });

  it('rejects empty and explicit error envelopes', () => {
    expect(() => assertRoleServiceSucceeded(undefined)).toThrow(
      'empty response'
    );
    expect(() =>
      assertRoleServiceSucceeded({ error: 'service unavailable' })
    ).toThrow('service unavailable');
  });
});
