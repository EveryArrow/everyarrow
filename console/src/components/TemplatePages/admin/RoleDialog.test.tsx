import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import { RoleTemplate } from '../../../models/everyarrow/Role';

vi.mock('../../../hooks/useBackend', () => ({
  sendEvent: vi.fn(),
  sendQuery: vi.fn(),
}));

import { RoleFormFields, submitRoleDialog } from './RoleDialog';

const mutableTemplate: RoleTemplate = {
  id: 'editable-template',
  template_key: 'APP_ADMIN',
  display_name: 'Console Administrator',
  default_role_name: 'Console Administrator',
  scope: 'CONSOLE',
  description: 'Manage console access.',
  system_managed: true,
  ux_visible: true,
  assignable_in_ux: true,
  mutable_in_ux: true,
  max_active_assignments: null,
  is_active_row: true,
};

const managedTemplate: RoleTemplate = {
  ...mutableTemplate,
  id: 'billing-template',
  template_key: 'BILLING_MANAGER',
  display_name: 'Billing Manager',
  default_role_name: 'Billing Manager',
  scope: 'CUSTOMER',
  description: 'Read execution-credit status and usage.',
  mutable_in_ux: false,
};

const renderFields = (template: RoleTemplate) =>
  renderToStaticMarkup(
    <RoleFormFields
      mode="create"
      draft={{
        templateId: template.id,
        roleName: 'Operator role',
        roleDescription: 'Operator description',
      }}
      errors={{}}
      templates={[template]}
      selectedTemplate={template}
      templatesLoading={false}
      disabled={false}
      onChange={vi.fn()}
    />
  );

describe('Role dialog fields', () => {
  it('shows the template, editable operator fields, and readable access summary', () => {
    const markup = renderFields(mutableTemplate);

    expect(markup).toContain('Role template');
    expect(markup).toContain('Role name');
    expect(markup).toContain('Description');
    expect(markup).toContain('Access summary');
    expect(markup).toContain('Console scope. Manage console access.');
  });

  it('hides editable defaults for a managed template', () => {
    const markup = renderFields(managedTemplate);

    expect(markup).toContain('server-owned role name and description');
    expect(markup).not.toContain('id="role-name"');
    expect(markup).not.toContain('id="role-description"');
    expect(markup).not.toContain('created_at');
    expect(markup).not.toContain('updated_at');
    expect(markup).not.toContain('is_system_role');
  });

  it('renders accessible validation feedback', () => {
    const markup = renderToStaticMarkup(
      <RoleFormFields
        mode="create"
        draft={{ templateId: '', roleName: '', roleDescription: '' }}
        errors={{ templateId: 'Choose a role template.' }}
        templates={[mutableTemplate]}
        selectedTemplate={undefined}
        templatesLoading={false}
        disabled={false}
        onChange={vi.fn()}
      />
    );

    expect(markup).toContain('aria-invalid="true"');
    expect(markup).toContain('aria-describedby="role-template-error"');
    expect(markup).toContain('Choose a role template.');
  });

  it('keeps the dialog open and returns an actionable save error', async () => {
    const onSave = vi
      .fn()
      .mockRejectedValue(new Error('Role name already exists'));
    const onOpenChange = vi.fn();
    const draft = {
      templateId: mutableTemplate.id,
      roleName: 'Duplicate role',
      roleDescription: '',
    };

    await expect(
      submitRoleDialog(draft, mutableTemplate, onSave, onOpenChange)
    ).resolves.toBe('Role name already exists');
    expect(onSave).toHaveBeenCalledOnce();
    expect(onOpenChange).not.toHaveBeenCalled();
  });

  it('closes the dialog exactly once after a confirmed save', async () => {
    const onSave = vi.fn().mockResolvedValue(undefined);
    const onOpenChange = vi.fn();
    const draft = {
      templateId: mutableTemplate.id,
      roleName: 'Operations role',
      roleDescription: '',
    };

    await expect(
      submitRoleDialog(draft, mutableTemplate, onSave, onOpenChange)
    ).resolves.toBeNull();
    expect(onSave).toHaveBeenCalledOnce();
    expect(onOpenChange).toHaveBeenCalledOnce();
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });
});
