import { useEffect, useMemo, useRef, useState } from 'react';
import { useToolbarAction } from '../../../hooks/useToolbarAction';
import { useCustomEventListener } from 'react-custom-events';
import { toast } from 'sonner';
import { ShieldCheck } from 'lucide-react';
import useRoles from '../../../hooks/useRoles';
import useRoleTemplates from '../../../hooks/useRoleTemplates';
import { Role } from '../../../models/everyarrow/Role';
import {
  createRole,
  deleteRole,
  eligibleRoleTemplates,
  isRoleMutable,
  roleId,
  RoleDraft,
  roleSelectionPolicy,
  updateRole,
} from '../../../services/roleManagement';
import { useSecurityRolesStore } from '../../../store/securityRolesStore';
import RoleDialog, { RoleDialogMode } from './RoleDialog';
import RoleCapabilityEditor from './RoleCapabilityEditor';
import { useLocation } from 'react-router-dom';
import { recordedScope } from '../../../services/effectiveCapabilityScope';

export default function AdminRoles() {
  const {
    data: roles = [],
    error: rolesError,
    isLoading: rolesLoading,
    isValidating: rolesValidating,
    mutate: mutateRoles,
  } = useRoles();
  const {
    data: templates = [],
    isLoading: templatesLoading,
    isValidating: templatesValidating,
    mutate: mutateTemplates,
  } = useRoleTemplates();
  const [focusedRow, setFocusedRow] = useState(-1);
  const [selectedRole, setSelectedRoleState] = useState<Role | null>(null);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [dialogMode, setDialogMode] = useState<RoleDialogMode>('create');
  const { search } = useLocation();
  const requestedRole = new URLSearchParams(search).get('role_id');
  const appliedRoleLink = useRef<string | null | undefined>(undefined);
  const setSelectedRolePolicy = useSecurityRolesStore(
    (state) => state.setSelectedRole
  );

  const createTemplates = useMemo(
    () => eligibleRoleTemplates(templates, roles),
    [roles, templates]
  );
  const dialogTemplates = dialogMode === 'create' ? createTemplates : templates;
  useEffect(() => {
    if (rolesLoading) return;
    const newRoleLink = requestedRole !== appliedRoleLink.current;
    const target = newRoleLink
      ? requestedRole
      : selectedRole
        ? roleId(selectedRole)
        : null;
    appliedRoleLink.current = requestedRole;
    if (!target) return;
    const index = roles.findIndex((role) => roleId(role) === target);
    if (index < 0) {
      setSelectedRoleState(null);
      setFocusedRow(-1);
      setSelectedRolePolicy(null);
      setDialogOpen(false);
    } else if (!selectedRole || roleId(selectedRole) !== target) {
      setSelectedRoleState(roles[index]);
      setFocusedRow(index);
      setSelectedRolePolicy(roleSelectionPolicy(roles[index]));
    }
  }, [requestedRole, roles, rolesLoading, selectedRole, setSelectedRolePolicy]);

  useEffect(
    () => () => {
      setSelectedRolePolicy(null);
    },
    [setSelectedRolePolicy]
  );

  const clearSelection = () => {
    setFocusedRow(-1);
    setSelectedRoleState(null);
    setSelectedRolePolicy(null);
  };

  const refresh = async () => {
    clearSelection();
    await Promise.all([mutateRoles(), mutateTemplates()]);
  };

  const openCreate = () => {
    setDialogMode('create');
    setDialogOpen(true);
  };

  const openEdit = () => {
    if (focusedRow === -1 || !selectedRole) {
      toast.warning('Select a role from the grid.');
      return;
    }
    if (!isRoleMutable(selectedRole)) {
      toast.info('This role is managed by EveryArrow and cannot be edited.');
      return;
    }
    setDialogMode('edit');
    setDialogOpen(true);
  };

  useCustomEventListener('onRolesGridRefresh', () => {
    void refresh();
  });
  useToolbarAction('onRolesGridAdd', openCreate);
  useToolbarAction(
    'onRolesGridEdit',
    focusedRow !== -1 && selectedRole && isRoleMutable(selectedRole)
      ? openEdit
      : undefined
  );
  useToolbarAction(
    'onRolesGridDelete',
    focusedRow !== -1 &&
      selectedRole &&
      roleSelectionPolicy(selectedRole)?.isDeletable
      ? () => {
          if (focusedRow === -1 || !selectedRole) {
            toast.warning('Select a role from the grid.');
            return;
          }
          if (!roleSelectionPolicy(selectedRole)?.isDeletable) {
            toast.info(
              'This role is managed by EveryArrow and cannot be deleted.'
            );
            return;
          }
          if (!window.confirm(`Delete role "${selectedRole.role_name}"?`)) {
            return;
          }
          void removeSelectedRole(selectedRole);
        }
      : undefined
  );

  const removeSelectedRole = async (role: Role) => {
    try {
      await deleteRole(role);
      await refresh();
      toast.success(`Role ${role.role_name} deleted.`);
    } catch (error) {
      toast.error(
        error instanceof Error
          ? error.message
          : 'The role could not be deleted.'
      );
    }
  };

  const saveRole = async (draft: RoleDraft) => {
    if (dialogMode === 'create') {
      const template = createTemplates.find(
        (candidate) => candidate.id === draft.templateId
      );
      if (!template) {
        throw new Error('The selected role template is no longer available.');
      }
      await createRole(draft, template);
      await refresh();
      toast.success('Role created.');
      return;
    }

    if (!selectedRole) {
      throw new Error('Select a role to edit.');
    }
    await updateRole(selectedRole, draft);
    await refresh();
    toast.success('Role updated.');
  };

  const selectRole = (role: Role, rowIndex: number) => {
    setFocusedRow(rowIndex);
    setSelectedRoleState(role);
    setSelectedRolePolicy(roleSelectionPolicy(role));
  };

  return (
    <div className="space-y-6 p-6">
      <div>
        <h1 className="text-2xl font-semibold text-slate-900">Roles</h1>
        <p className="mt-1 text-sm text-slate-500">
          Create roles from approved access templates and assign them from
          Access Assignments.
        </p>
      </div>

      <div className="overflow-x-auto rounded-lg bg-white shadow-md">
        <table className="w-full min-w-[900px] border-collapse text-left text-sm">
          <thead className="bg-slate-100 text-slate-700">
            <tr>
              {[
                'Role',
                'Template',
                'Access scope',
                'Policy',
                'Description',
              ].map((heading) => (
                <th key={heading} className="border-b px-4 py-3 font-semibold">
                  {heading}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {roles.map((role, index) => (
              <tr
                key={role.role_id}
                tabIndex={0}
                aria-selected={focusedRow === index}
                className={`cursor-pointer border-b hover:bg-orange-50 ${focusedRow === index ? 'bg-orange-100' : 'odd:bg-white even:bg-slate-50'}`}
                onClick={() => selectRole(role, index)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' || event.key === ' ')
                    selectRole(role, index);
                }}
              >
                <td className="px-4 py-3">{role.role_name}</td>
                <td className="px-4 py-3">{role.template_display_name}</td>
                <td className="px-4 py-3">
                  {recordedScope(role.scope, role.customer_id, role.console_id)}
                  {role.scope_target_name ? ` · ${role.scope_target_name}` : ''}
                </td>
                <td className="px-4 py-3">
                  {isRoleMutable(role) ? (
                    <span className="text-slate-500">Editable</span>
                  ) : (
                    <span className="inline-flex items-center gap-1 rounded-full bg-slate-200 px-2 py-1 text-xs font-semibold text-slate-700">
                      <ShieldCheck className="h-3.5 w-3.5" /> Managed
                    </span>
                  )}
                </td>
                <td className="px-4 py-3">{role.role_description}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {(rolesLoading || rolesValidating) && (
          <p className="p-4 text-sm text-slate-500">Loading roles...</p>
        )}
        {!rolesLoading && roles.length === 0 && (
          <p className="p-4 text-sm text-slate-500">
            {rolesError
              ? 'Roles could not be loaded.'
              : 'No roles are available.'}
          </p>
        )}
      </div>

      {selectedRole ? (
        <RoleCapabilityEditor
          key={roleId(selectedRole)}
          role={selectedRole}
          onSaved={() => void mutateRoles()}
        />
      ) : (
        <div className="rounded-xl border border-dashed border-slate-300 bg-white p-6 text-center text-sm text-slate-500">
          Select a role to review or change its capabilities.
        </div>
      )}

      <RoleDialog
        open={dialogOpen}
        mode={dialogMode}
        role={dialogMode === 'edit' ? selectedRole : null}
        templates={dialogTemplates}
        templatesLoading={templatesLoading || templatesValidating}
        onOpenChange={setDialogOpen}
        onSave={async (draft) => saveRole(draft)}
      />
    </div>
  );
}
