import { useEffect, useMemo, useState } from 'react';
import {
  KeyRound,
  Plus,
  RefreshCw,
  RotateCw,
  ShieldMinus,
  Trash2,
} from 'lucide-react';
import { toast } from 'sonner';
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '../../../alert-dialog';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import {
  assignProjectRole,
  issueProjectPrincipalCredential,
  revokeProjectPrincipalCredential,
  revokeProjectRole,
} from '../../../../projects/projectAccessService';
import type {
  ProjectAccessPrincipal,
  ProjectCredentialMetadata,
  ProjectRoleAssignment,
} from '../../../../projects/projectAccessTypes';
import { useProjectAccess } from '../../../../projects/useProjectAccess';
import ProjectAssignmentDialog from './ProjectAssignmentDialog';
import ProjectCredentialDialog from './ProjectCredentialDialog';

interface ProjectAccessProps {
  projectId: string;
  readOnly?: boolean;
}

export default function ProjectAccess({
  projectId,
  readOnly = false,
}: ProjectAccessProps) {
  const access = useProjectAccess(projectId);
  const [selectedAssignmentId, setSelectedAssignmentId] = useState<
    string | null
  >(null);
  const [selectedPrincipalId, setSelectedPrincipalId] = useState<string | null>(
    null
  );
  const [selectedCredentialId, setSelectedCredentialId] = useState<
    string | null
  >(null);
  const [assignmentOpen, setAssignmentOpen] = useState(false);
  const [credentialOpen, setCredentialOpen] = useState(false);
  const [rotateCredential, setRotateCredential] =
    useState<ProjectCredentialMetadata | null>(null);
  const [revokeAssignmentOpen, setRevokeAssignmentOpen] = useState(false);
  const [revokeCredentialOpen, setRevokeCredentialOpen] = useState(false);
  const [saving, setSaving] = useState(false);

  const projection = access.data;
  const selectedAssignment = projection?.assignments.find(
    (assignment) => assignment.assignment_id === selectedAssignmentId
  );
  const selectedPrincipal =
    projection?.principals.find(
      (principal) => principal.principal_id === selectedPrincipalId
    ) || null;
  const selectedCredential = useMemo(
    () =>
      projection?.principals
        .flatMap((principal) => principal.credentials)
        .find(
          (credential) => credential.credential_id === selectedCredentialId
        ) || null,
    [projection, selectedCredentialId]
  );

  useEffect(() => {
    if (
      selectedAssignmentId &&
      !projection?.assignments.some(
        (assignment) => assignment.assignment_id === selectedAssignmentId
      )
    ) {
      setSelectedAssignmentId(null);
    }
    if (
      selectedPrincipalId &&
      !projection?.principals.some(
        (principal) => principal.principal_id === selectedPrincipalId
      )
    ) {
      setSelectedPrincipalId(null);
      setSelectedCredentialId(null);
    }
  }, [projection, selectedAssignmentId, selectedPrincipalId]);

  const refresh = async () => {
    try {
      await access.mutate();
    } catch {
      // SWR displays the backend error and keeps the current projection visible.
    }
  };

  if (access.isLoading) {
    return <ProjectAccessState message="Loading project access..." />;
  }
  if (access.error || !projection) {
    return (
      <ProjectAccessState
        tone="error"
        message={
          access.error instanceof Error
            ? access.error.message
            : 'Project Access could not be loaded.'
        }
      />
    );
  }

  const archived = readOnly || projection.project_status !== 'ACTIVE';

  const assign = async (principalId: string, roleId: string) => {
    await assignProjectRole(projectId, principalId, roleId);
    await access.mutate();
    toast.success('Project role assigned.');
  };

  const revokeAssignment = async () => {
    if (!selectedAssignment) return;
    setSaving(true);
    try {
      await revokeProjectRole(projectId, selectedAssignment.assignment_id);
      await access.mutate();
      setSelectedAssignmentId(null);
      setRevokeAssignmentOpen(false);
      toast.success('Project role revoked.');
    } catch (reason) {
      toast.error(
        reason instanceof Error
          ? reason.message
          : 'The project role could not be revoked.'
      );
    } finally {
      setSaving(false);
    }
  };

  const issueCredential = async (principalId: string, name: string) => {
    const issued = await issueProjectPrincipalCredential(
      projectId,
      principalId,
      name
    );
    await access.mutate();
    return issued;
  };

  const revokeCredential = async (credentialId: string) => {
    await revokeProjectPrincipalCredential(credentialId);
    await access.mutate();
    setSelectedCredentialId(null);
  };

  const confirmCredentialRevoke = async () => {
    if (!selectedCredential) return;
    setSaving(true);
    try {
      await revokeCredential(selectedCredential.credential_id);
      setRevokeCredentialOpen(false);
      toast.success('Principal API key revoked.');
    } catch (reason) {
      toast.error(
        reason instanceof Error
          ? reason.message
          : 'The API key could not be revoked.'
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Project access</div>
            <div className="text-xs text-slate-300">
              {projection.assignments.length} active assignments ·
              Security-managed principals and keys
            </div>
          </div>
        }
      >
        <WorkspaceToolbarButton
          onClick={() => void refresh()}
          disabled={access.isValidating}
        >
          <RefreshCw className="h-4 w-4" /> Refresh
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          tone="primary"
          onClick={() => setAssignmentOpen(true)}
          disabled={archived}
        >
          <Plus className="h-4 w-4" /> Assign role
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={() => {
            setRotateCredential(null);
            setCredentialOpen(true);
          }}
          disabled={archived || !selectedPrincipal}
        >
          <KeyRound className="h-4 w-4" /> Issue key
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={() => {
            setRotateCredential(selectedCredential);
            setCredentialOpen(true);
          }}
          disabled={archived || !selectedPrincipal || !selectedCredential}
        >
          <RotateCw className="h-4 w-4" /> Rotate key
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          tone="danger"
          onClick={() => setRevokeAssignmentOpen(true)}
          disabled={archived || !selectedAssignment}
        >
          <ShieldMinus className="h-4 w-4" /> Revoke role
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          tone="danger"
          onClick={() => setRevokeCredentialOpen(true)}
          disabled={archived || !selectedCredential}
        >
          <Trash2 className="h-4 w-4" /> Revoke key
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>

      <div className="border-b border-slate-200 bg-orange-50 px-4 py-3 text-sm text-slate-700">
        Principals, roles, and individualized API keys remain owned by top-level
        Security. This view projects their assignments and credential status
        into the selected project.
      </div>

      <section aria-labelledby="project-assignments-heading">
        <h2
          id="project-assignments-heading"
          className="px-4 pt-5 text-sm font-semibold text-slate-900"
        >
          Active role assignments
        </h2>
        <AssignmentTable
          assignments={projection.assignments}
          selectedId={selectedAssignmentId}
          onSelect={setSelectedAssignmentId}
        />
      </section>

      <section
        className="border-t border-slate-200"
        aria-labelledby="project-principals-heading"
      >
        <h2
          id="project-principals-heading"
          className="px-4 pt-5 text-sm font-semibold text-slate-900"
        >
          Security principals and API keys
        </h2>
        <PrincipalCredentialTable
          principals={projection.principals}
          selectedPrincipalId={selectedPrincipalId}
          selectedCredentialId={selectedCredentialId}
          onSelect={(principalId, credentialId) => {
            setSelectedPrincipalId(principalId);
            setSelectedCredentialId(credentialId);
          }}
        />
      </section>

      <ProjectAssignmentDialog
        open={assignmentOpen}
        projection={projection}
        onOpenChange={setAssignmentOpen}
        onAssign={assign}
      />
      <ProjectCredentialDialog
        open={credentialOpen}
        principal={selectedPrincipal}
        replacing={rotateCredential}
        onOpenChange={(open) => {
          setCredentialOpen(open);
          if (!open) setRotateCredential(null);
        }}
        onIssue={issueCredential}
        onRevokeReplaced={async (credentialId) => {
          await revokeCredential(credentialId);
          toast.success('Principal API key rotated.');
        }}
      />

      <ProjectAccessConfirmation
        open={revokeAssignmentOpen}
        title="Revoke project role?"
        description={`${selectedAssignment?.principal_display_name || 'This principal'} will lose the ${selectedAssignment?.role_name || 'selected'} role in this project. The Security principal and role will remain available.`}
        action="Revoke role"
        saving={saving}
        onOpenChange={setRevokeAssignmentOpen}
        onConfirm={revokeAssignment}
      />
      <ProjectAccessConfirmation
        open={revokeCredentialOpen}
        title="Revoke principal API key?"
        description={`${selectedCredential?.name || 'This key'} will stop authenticating immediately. The principal and project assignments are unchanged.`}
        action="Revoke key"
        saving={saving}
        onOpenChange={setRevokeCredentialOpen}
        onConfirm={confirmCredentialRevoke}
      />
    </div>
  );
}

function AssignmentTable({
  assignments,
  selectedId,
  onSelect,
}: {
  assignments: ProjectRoleAssignment[];
  selectedId: string | null;
  onSelect: (assignmentId: string) => void;
}) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[760px] text-left text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
          <tr>
            <th className="w-12 px-4 py-3">
              <span className="sr-only">Select assignment</span>
            </th>
            <th className="px-4 py-3">Principal</th>
            <th className="px-4 py-3">Role</th>
            <th className="px-4 py-3">Scope</th>
            <th className="px-4 py-3">Assigned</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {assignments.map((assignment) => (
            <tr
              key={assignment.assignment_id}
              className={
                selectedId === assignment.assignment_id
                  ? 'bg-orange-50'
                  : 'hover:bg-slate-50'
              }
              onClick={() => onSelect(assignment.assignment_id)}
            >
              <td className="px-4 py-3">
                <input
                  type="radio"
                  name="project-assignment"
                  aria-label={`Select ${assignment.principal_display_name} ${assignment.role_name}`}
                  checked={selectedId === assignment.assignment_id}
                  onChange={() => onSelect(assignment.assignment_id)}
                />
              </td>
              <td className="px-4 py-3">
                <div className="font-medium text-slate-900">
                  {assignment.principal_display_name}
                </div>
                <div className="text-xs text-slate-500">
                  {assignment.principal_email}
                </div>
              </td>
              <td className="px-4 py-3 text-slate-700">
                {assignment.role_name}
              </td>
              <td className="px-4 py-3 text-slate-600">Project</td>
              <td className="px-4 py-3 text-slate-500">
                {formatDate(assignment.created_at)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {assignments.length === 0 ? (
        <div className="p-8 text-center text-sm text-slate-500">
          No active roles are assigned to this project.
        </div>
      ) : null}
    </div>
  );
}

function PrincipalCredentialTable({
  principals,
  selectedPrincipalId,
  selectedCredentialId,
  onSelect,
}: {
  principals: ProjectAccessPrincipal[];
  selectedPrincipalId: string | null;
  selectedCredentialId: string | null;
  onSelect: (principalId: string, credentialId: string | null) => void;
}) {
  const rows = principals.flatMap<{ principal: ProjectAccessPrincipal; credential: ProjectAccessPrincipal['credentials'][number] | null }>((principal) =>
    principal.credentials.length > 0
      ? principal.credentials.map((credential) => ({ principal, credential }))
      : [{ principal, credential: null }]
  );
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[900px] text-left text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
          <tr>
            <th className="w-12 px-4 py-3">
              <span className="sr-only">Select principal or key</span>
            </th>
            <th className="px-4 py-3">Principal</th>
            <th className="px-4 py-3">Type</th>
            <th className="px-4 py-3">Credential</th>
            <th className="px-4 py-3">Prefix</th>
            <th className="px-4 py-3">Expires</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rows.map(({ principal, credential }) => {
            const rowId =
              credential?.credential_id ||
              `principal:${principal.principal_id}`;
            const selected = credential
              ? credential.credential_id === selectedCredentialId
              : principal.principal_id === selectedPrincipalId &&
                !selectedCredentialId;
            return (
              <tr
                key={rowId}
                className={selected ? 'bg-orange-50' : 'hover:bg-slate-50'}
                onClick={() =>
                  onSelect(
                    principal.principal_id,
                    credential?.credential_id || null
                  )
                }
              >
                <td className="px-4 py-3">
                  <input
                    type="radio"
                    name="project-principal-key"
                    aria-label={`Select ${principal.display_name}${credential ? ` ${credential.name}` : ''}`}
                    checked={selected}
                    onChange={() =>
                      onSelect(
                        principal.principal_id,
                        credential?.credential_id || null
                      )
                    }
                  />
                </td>
                <td className="px-4 py-3">
                  <div className="font-medium text-slate-900">
                    {principal.display_name}
                  </div>
                  <div className="text-xs text-slate-500">
                    {principal.email}
                  </div>
                </td>
                <td className="px-4 py-3 text-slate-600">
                  {principal.principal_type || 'Principal'}
                </td>
                <td className="px-4 py-3 text-slate-700">
                  {credential?.name || 'No active API key'}
                </td>
                <td className="px-4 py-3 font-mono text-xs text-slate-600">
                  {credential?.key_prefix || '—'}
                </td>
                <td className="px-4 py-3 text-slate-500">
                  {credential?.expires_at
                    ? formatDate(credential.expires_at)
                    : 'No expiry'}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {principals.length === 0 ? (
        <div className="p-8 text-center text-sm text-slate-500">
          No active Security principals are available in this customer scope.
        </div>
      ) : null}
    </div>
  );
}

function ProjectAccessConfirmation({
  open,
  title,
  description,
  action,
  saving,
  onOpenChange,
  onConfirm,
}: {
  open: boolean;
  title: string;
  description: string;
  action: string;
  saving: boolean;
  onOpenChange: (open: boolean) => void;
  onConfirm: () => Promise<void>;
}) {
  return (
    <AlertDialog
      open={open}
      onOpenChange={(next) => !saving && onOpenChange(next)}
    >
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>{title}</AlertDialogTitle>
          <AlertDialogDescription>{description}</AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel disabled={saving}>Cancel</AlertDialogCancel>
          <AlertDialogAction
            disabled={saving}
            onClick={(event) => {
              event.preventDefault();
              void onConfirm();
            }}
          >
            {saving ? 'Working...' : action}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}

function ProjectAccessState({
  message,
  tone = 'neutral',
}: {
  message: string;
  tone?: 'neutral' | 'error';
}) {
  return (
    <div
      role={tone === 'error' ? 'alert' : undefined}
      className={`rounded-lg border p-6 text-sm ${tone === 'error' ? 'border-red-200 bg-red-50 text-red-800' : 'border-slate-200 bg-white text-slate-600'}`}
    >
      {message}
    </div>
  );
}

function formatDate(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? '—'
    : new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' }).format(date);
}
