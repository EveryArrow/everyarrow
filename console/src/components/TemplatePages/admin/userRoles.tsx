import { useEffect, useMemo, useState } from 'react';
import { Check, LucideIcon, Search, Shield, UserRound, X } from 'lucide-react';
import { toast } from 'sonner';
import { sendEvent } from '../../../hooks/useBackend';
import useRoles from '../../../hooks/useRoles';
import useUserRoles, {
  PrincipalRoleAssignment,
} from '../../../hooks/useUserRoles';
import useUsers from '../../../hooks/useUsers';
import { Role } from '../../../models/everyarrow/Role';
import User from '../../../models/User';
import { useUserStore } from '../../../store/userStore';
import { cn } from '../../../utils';
import { assertServiceSucceeded } from '../../../services/platformUsers';
import { useActiveProjectId } from '../../../projects/useActiveProjectId';
import { useConsoleStore } from '../../../store/consoleStore';
import { recordedScope } from '../../../services/effectiveCapabilityScope';
import { Link } from 'react-router-dom';
import {
  EffectiveCapability,
  groupEffectiveCapabilities,
  loadPrincipalEffectiveCapabilities,
} from '../../../services/securityCapabilities';

const roleId = (role: Role) => role.role_id || role.id || '';

const roleTarget = (role: Role) => {
  const scope = role.scope || 'Unresolved scope';
  const target =
    role.scope_target_name ||
    recordedScope(scope, role.customer_id, role.console_id);
  return role.scope_target_name ? `${target} · ${scope}` : target;
};

const roleLabel = (role: Role) => `${role.role_name} ${roleTarget(role)}`;

export default function AdminUserRoles() {
  const { data: users = [], isLoading: usersLoading } = useUsers();
  const signedInUser = useUserStore((state) => state.userInfo);
  const [selectedPrincipalId, setSelectedPrincipalId] = useState<string>('');
  const [userSearch, setUserSearch] = useState('');

  useEffect(() => {
    if (
      (!selectedPrincipalId ||
        !users.some((user) => user.principal_id === selectedPrincipalId)) &&
      users.length > 0
    ) {
      const preferredUser =
        users.find(
          (user) =>
            user.principal_id === signedInUser.principal_id ||
            (user.email &&
              signedInUser.email &&
              user.email.toLowerCase() === signedInUser.email.toLowerCase())
        ) ??
        users.find((user) => user.principal_type === 'human_user') ??
        users[0];
      setSelectedPrincipalId(preferredUser.principal_id ?? '');
    }
  }, [
    selectedPrincipalId,
    signedInUser.email,
    signedInUser.principal_id,
    users,
  ]);

  const visibleUsers = useMemo(() => {
    const query = userSearch.trim().toLowerCase();
    if (!query) return users;
    return users.filter((user) =>
      `${user.display_name || ''} ${user.email || ''}`
        .toLowerCase()
        .includes(query)
    );
  }, [userSearch, users]);

  const selectedUser = users.find(
    (user) => user.principal_id === selectedPrincipalId
  );

  return (
    <div className="grid min-h-full grid-cols-1 gap-6 p-6 lg:grid-cols-[minmax(260px,320px)_1fr]">
      <section className="rounded-xl border border-slate-200 bg-white shadow-sm">
        <div className="border-b border-slate-200 p-5">
          <h1 className="text-lg font-semibold text-slate-900">Principals</h1>
          <p className="mt-1 text-sm text-slate-500">
            Choose who you want to grant access to.
          </p>
          <label className="mt-4 flex items-center gap-2 rounded-lg border border-slate-200 px-3 py-2">
            <Search className="h-4 w-4 text-slate-400" />
            <input
              value={userSearch}
              onChange={(event) => setUserSearch(event.target.value)}
              placeholder="Search principals"
              className="min-w-0 flex-1 border-0 bg-transparent text-sm outline-none"
            />
          </label>
        </div>
        <div className="max-h-[calc(100vh-260px)] overflow-auto p-2">
          {usersLoading ? (
            <p className="p-4 text-sm text-slate-500">Loading principals...</p>
          ) : (
            visibleUsers.map((user) => (
              <UserButton
                key={user.principal_id}
                user={user}
                selected={user.principal_id === selectedPrincipalId}
                onClick={() => setSelectedPrincipalId(user.principal_id ?? '')}
              />
            ))
          )}
        </div>
      </section>

      {selectedUser?.principal_id ? (
        <RoleAssignments
          user={{ ...selectedUser, principal_id: selectedUser.principal_id }}
        />
      ) : (
        <section className="grid place-items-center rounded-xl border border-dashed border-slate-300 bg-white text-slate-500">
          Select a principal to manage role assignments.
        </section>
      )}
    </div>
  );
}

function UserButton({
  user,
  selected,
  onClick,
}: {
  user: User;
  selected: boolean;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={cn(
        'mb-1 flex w-full items-center gap-3 rounded-lg px-3 py-3 text-left transition-colors',
        selected
          ? 'bg-orange-50 text-orange-950 ring-1 ring-orange-300'
          : 'hover:bg-slate-50'
      )}
    >
      <span className="grid h-9 w-9 shrink-0 place-items-center rounded-full bg-slate-100">
        <UserRound className="h-4 w-4" />
      </span>
      <span className="min-w-0">
        <span className="block truncate text-sm font-medium">
          {user.display_name || user.email || 'Unnamed user'}
        </span>
        <span className="block truncate text-xs text-slate-500">
          {user.email || 'No email'}
        </span>
        {user.principal_type && user.principal_type !== 'human_user' && (
          <span className="mt-1 block text-[11px] font-medium uppercase tracking-wide text-slate-400">
            {user.principal_type.replace(/_/g, ' ')}
          </span>
        )}
      </span>
    </button>
  );
}

function RoleAssignments({ user }: { user: User & { principal_id: string } }) {
  const { data: roles = [], isLoading: rolesLoading } = useRoles();
  const {
    data: assignments = [],
    isLoading: assignmentsLoading,
    mutate: refreshAssignments,
  } = useUserRoles(user.principal_id);
  const [pendingRoleId, setPendingRoleId] = useState<string>();
  const [accessVersion, setAccessVersion] = useState(0);

  const activeAssignments = useMemo(
    () =>
      assignments.filter((assignment) => assignment.is_active_row !== false),
    [assignments]
  );
  const assignmentByRole = useMemo(
    () =>
      new Map(
        activeAssignments.map((assignment) => [assignment.role_id, assignment])
      ),
    [activeAssignments]
  );
  const uniqueRoles = useMemo(
    () =>
      Array.from(new Map(roles.map((role) => [roleId(role), role])).values()),
    [roles]
  );
  const assignedRoles = uniqueRoles.filter((role) =>
    assignmentByRole.has(roleId(role))
  );
  const availableRoles = uniqueRoles.filter(
    (role) =>
      !assignmentByRole.has(roleId(role)) && role.is_assignable_in_ux !== false
  );
  const isHumanUser = user.principal_type === 'human_user';

  const assignRole = async (role: Role) => {
    const id = roleId(role);
    setPendingRoleId(id);
    try {
      const response = await sendEvent(null, {
        type: 'create_principal_role_assignment',
        params: { principal_id: user.principal_id, role_id: id },
      });
      assertServiceSucceeded(response);
      await refreshAssignments();
      setAccessVersion((current) => current + 1);
      toast.success(
        `${role.role_name} assigned to ${user.display_name || user.email}`
      );
    } catch (error) {
      toast.error(`Could not assign role: ${String(error)}`);
    } finally {
      setPendingRoleId(undefined);
    }
  };

  const removeRole = async (role: Role) => {
    const id = roleId(role);
    if (
      activeAssignments.filter((assignment) => assignment.role_id === id)
        .length !== 1
    ) {
      toast.error(
        'Choose an explicit assignment target before removing this role.'
      );
      return;
    }
    const assignment = assignmentByRole.get(id) as
      | PrincipalRoleAssignment
      | undefined;
    if (!assignment) return;

    setPendingRoleId(id);
    try {
      const response = await sendEvent(null, {
        type: 'delete_principal_role_assignment',
        params: { assignment_id: assignment.assignment_id },
      });
      assertServiceSucceeded(response);
      await refreshAssignments();
      setAccessVersion((current) => current + 1);
      toast.success(
        `${role.role_name} removed from ${user.display_name || user.email}`
      );
    } catch (error) {
      toast.error(`Could not remove role: ${String(error)}`);
    } finally {
      setPendingRoleId(undefined);
    }
  };

  return (
    <section className="rounded-xl border border-slate-200 bg-white shadow-sm">
      <header className="border-b border-slate-200 p-6">
        <div className="flex items-center gap-3">
          <span className="grid h-11 w-11 place-items-center rounded-xl bg-slate-900 text-white">
            <Shield className="h-5 w-5" />
          </span>
          <div>
            <h2 className="text-xl font-semibold text-slate-900">
              {user.display_name || user.email}
            </h2>
            <p className="text-sm text-slate-500">
              Assign roles to grant access; remove them to revoke access.
            </p>
          </div>
        </div>
      </header>

      {rolesLoading || assignmentsLoading ? (
        <p className="p-6 text-sm text-slate-500">Loading role assignments…</p>
      ) : (
        <div className="grid grid-cols-1 gap-6 p-6 xl:grid-cols-2">
          <RoleList
            title="Assigned roles"
            description="Recorded role assignments and their actual scopes."
            roles={assignedRoles}
            assignments={activeAssignments}
            emptyMessage={
              !isHumanUser
                ? 'This identity has no direct role assignment.'
                : 'This user has no assigned roles.'
            }
            actionLabel="Remove"
            actionIcon={X}
            pendingRoleId={pendingRoleId}
            onAction={removeRole}
          />
          <RoleList
            title="Available roles"
            description="Roles that can be granted to this principal."
            roles={availableRoles}
            emptyMessage="No assignable roles are available. Built-in system roles are managed by the local bootstrap."
            actionLabel="Assign"
            actionIcon={Check}
            pendingRoleId={pendingRoleId}
            onAction={assignRole}
          />
          <EffectiveAccess
            principalId={user.principal_id}
            refreshVersion={accessVersion}
          />
        </div>
      )}
    </section>
  );
}

export function EffectiveAccess({
  principalId,
  refreshVersion,
}: {
  principalId: string;
  refreshVersion: number;
}) {
  const [capabilities, setCapabilities] = useState<EffectiveCapability[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>();
  const selectedProject = useActiveProjectId();
  const actor = useUserStore((state) => state.userInfo.principal_id);
  const consoleId = useConsoleStore((state) => state.consoleId);
  const [contextMode, setContextMode] = useState<'customer' | 'project'>(
    'customer'
  );
  const projectId = contextMode === 'project' ? selectedProject : null;
  const requestKey = JSON.stringify([
    actor,
    principalId,
    consoleId,
    projectId,
    contextMode,
    refreshVersion,
  ]);
  const [loadedKey, setLoadedKey] = useState<string>();

  useEffect(() => {
    const controller = new AbortController();
    let active = true;
    setLoading(true);
    setError(undefined);
    setCapabilities([]);
    if (!consoleId || (contextMode === 'project' && !projectId)) {
      setError('Select a project using the existing Projects selector.');
      setLoading(false);
      setLoadedKey(requestKey);
      return () => controller.abort();
    }
    loadPrincipalEffectiveCapabilities(principalId, controller, {
      consoleId,
      projectId,
    })
      .then((result) => {
        if (active) setCapabilities(result);
      })
      .catch((requestError) => {
        if (!active) return;
        setCapabilities([]);
        setError(
          requestError instanceof Error
            ? requestError.message
            : 'Effective access could not be loaded.'
        );
      })
      .finally(() => {
        if (active) {
          setLoading(false);
          setLoadedKey(requestKey);
        }
      });
    return () => {
      active = false;
      controller.abort();
    };
  }, [principalId, consoleId, projectId, contextMode, requestKey]);

  const effectiveCapabilities = useMemo(
    () => groupEffectiveCapabilities(capabilities),
    [capabilities]
  );

  return (
    <div className="xl:col-span-2">
      <h3 className="font-semibold text-slate-900">Effective access</h3>
      <p className="mb-4 text-sm text-slate-500">
        Recorded grants from assigned roles, not a verified authorization
        decision. Scope and domain checks still apply.
      </p>
      <label className="mb-3 block text-sm">
        Inspection scope
        <select
          value={contextMode}
          onChange={(event) =>
            setContextMode(event.target.value as 'customer' | 'project')
          }
        >
          <option value="customer">
            Customer / console grants (excludes project-only assignments)
          </option>
          <option value="project">Selected project and inherited grants</option>
        </select>
      </label>
      {contextMode === 'project' && (
        <p className="mb-3 text-sm">
          Project: {selectedProject || 'None selected'}. Use the existing
          Projects selector to change it.
        </p>
      )}
      {loading || loadedKey !== requestKey ? (
        <p className="rounded-lg border border-slate-200 p-5 text-sm text-slate-500">
          Loading effective access…
        </p>
      ) : error ? (
        <p
          role="alert"
          className="rounded-lg border border-red-200 bg-red-50 p-5 text-sm text-red-700"
        >
          {error}
        </p>
      ) : effectiveCapabilities.length === 0 ? (
        <p className="rounded-lg border border-dashed border-slate-300 p-5 text-center text-sm text-slate-500">
          No effective capabilities were returned for this identity.
        </p>
      ) : (
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
          {effectiveCapabilities.map(({ capability, grants }) => {
            return (
              <section
                key={capability.capability_id}
                className="rounded-lg border border-slate-200 bg-slate-50 p-4"
              >
                <h4 className="truncate text-sm font-semibold text-slate-900">
                  {capability.capability_name}
                </h4>
                <p className="mt-1 truncate text-xs text-slate-500">
                  {capability.source_secured_object_type_name} ·{' '}
                  {capability.source_secured_item}
                </p>
                <div className="mt-3 space-y-1 border-t border-slate-200 pt-3">
                  {grants.map((grant) => (
                    <p
                      key={`${grant.assignment_id}:${grant.role_capability_mapping_id}:${grant.project_id ?? 'global'}`}
                      className="text-xs text-slate-600"
                    >
                      <Link
                        to={`/security/roles?role_id=${encodeURIComponent(grant.role_id)}`}
                        className="font-medium text-slate-800 underline"
                      >
                        {grant.role_name}
                      </Link>{' '}
                      ·{' '}
                      {recordedScope(
                        grant.scope_kind,
                        grant.customer_id,
                        grant.console_id,
                        grant.project_id
                      )}
                    </p>
                  ))}
                </div>
              </section>
            );
          })}
        </div>
      )}
    </div>
  );
}

function RoleList({
  title,
  description,
  roles,
  emptyMessage,
  actionLabel,
  actionIcon: ActionIcon,
  pendingRoleId,
  onAction,
  assignments,
}: {
  title: string;
  description: string;
  roles: Role[];
  emptyMessage: string;
  actionLabel: string;
  actionIcon: LucideIcon;
  pendingRoleId?: string | undefined;
  onAction: (role: Role) => void;
  assignments?: PrincipalRoleAssignment[];
}) {
  return (
    <div>
      <h3 className="font-semibold text-slate-900">{title}</h3>
      <p className="mb-4 text-sm text-slate-500">{description}</p>
      <div className="space-y-2">
        {roles.length === 0 ? (
          <p className="rounded-lg border border-dashed border-slate-300 p-5 text-center text-sm text-slate-500">
            {emptyMessage}
          </p>
        ) : (
          roles
            .slice()
            .sort((left, right) =>
              roleLabel(left).localeCompare(roleLabel(right))
            )
            .map((role) => (
              <div
                key={roleId(role)}
                className="flex items-center justify-between gap-3 rounded-lg border border-slate-200 p-3"
              >
                <div className="min-w-0">
                  <p className="truncate text-sm font-medium text-slate-900">
                    {role.role_name}
                  </p>
                  <p className="truncate text-xs uppercase tracking-wide text-slate-500">
                    {roleTarget(role)}
                  </p>
                  {assignments
                    ?.filter(
                      (assignment) => assignment.role_id === roleId(role)
                    )
                    .map((assignment) => (
                      <p
                        key={assignment.assignment_id}
                        className="text-xs text-slate-600"
                      >
                        Assignment:{' '}
                        {recordedScope(
                          assignment.scope_kind,
                          assignment.customer_id,
                          assignment.console_id,
                          assignment.project_id
                        )}
                      </p>
                    ))}
                  {(assignments?.filter(
                    (assignment) => assignment.role_id === roleId(role)
                  ).length ?? 0) > 1 && (
                    <p className="text-xs">
                      Multiple assignments: removal requires an explicit
                      assignment target.
                    </p>
                  )}
                </div>
                <button
                  type="button"
                  disabled={
                    pendingRoleId != null ||
                    (assignments?.filter(
                      (assignment) => assignment.role_id === roleId(role)
                    ).length ?? 0) > 1
                  }
                  onClick={() => onAction(role)}
                  className="inline-flex items-center gap-1 rounded-md border border-slate-300 px-2.5 py-1.5 text-xs font-medium hover:bg-slate-50 disabled:opacity-50"
                >
                  <ActionIcon className="h-3.5 w-3.5" />
                  {pendingRoleId === roleId(role) ? 'Saving...' : actionLabel}
                </button>
              </div>
            ))
        )}
      </div>
    </div>
  );
}
