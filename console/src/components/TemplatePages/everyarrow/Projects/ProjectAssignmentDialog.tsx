import { FormEvent, useEffect, useMemo, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { Button } from '../../../button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../../dialog';
import { eligibleProjectRoles } from '../../../../projects/projectAccessService';
import type { ProjectSecurityProjection } from '../../../../projects/projectAccessTypes';

interface ProjectAssignmentDialogProps {
  open: boolean;
  projection: ProjectSecurityProjection;
  onOpenChange: (open: boolean) => void;
  onAssign: (principalId: string, roleId: string) => Promise<void>;
}

export default function ProjectAssignmentDialog({
  open,
  projection,
  onOpenChange,
  onAssign,
}: ProjectAssignmentDialogProps) {
  const [principalId, setPrincipalId] = useState('');
  const [roleId, setRoleId] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const roles = useMemo(
    () => (principalId ? eligibleProjectRoles(projection, principalId) : []),
    [principalId, projection]
  );

  useEffect(() => {
    if (!open) {
      setPrincipalId('');
      setRoleId('');
      setSaving(false);
      setError(null);
    }
  }, [open]);

  useEffect(() => {
    if (!roles.some((role) => role.role_id === roleId)) setRoleId('');
  }, [roleId, roles]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!principalId || !roleId) {
      setError('Choose a principal and an eligible role.');
      return;
    }
    setSaving(true);
    setError(null);
    try {
      await onAssign(principalId, roleId);
      onOpenChange(false);
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : 'The role could not be assigned.'
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={(next) => !saving && onOpenChange(next)}>
      <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>Assign project role</DialogTitle>
          <DialogDescription>
            Choose an existing Security principal and an eligible customer role.
            The assignment is scoped only to this project.
          </DialogDescription>
        </DialogHeader>
        <form className="space-y-5" onSubmit={submit}>
          <ProjectAccessSelect
            id="project-access-principal"
            label="Principal"
            value={principalId}
            disabled={saving}
            placeholder="Choose a principal"
            options={projection.principals.map((principal) => ({
              value: principal.principal_id,
              label: principal.email
                ? `${principal.display_name} (${principal.email})`
                : principal.display_name,
            }))}
            onChange={(value) => {
              setPrincipalId(value);
              setError(null);
            }}
          />
          <ProjectAccessSelect
            id="project-access-role"
            label="Role"
            value={roleId}
            disabled={saving || !principalId}
            placeholder={
              principalId && roles.length === 0
                ? 'No eligible roles remain'
                : 'Choose a role'
            }
            options={roles.map((role) => ({
              value: role.role_id,
              label: role.role_name,
            }))}
            onChange={(value) => {
              setRoleId(value);
              setError(null);
            }}
          />
          {error ? (
            <div
              role="alert"
              className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700"
            >
              {error}
            </div>
          ) : null}
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={saving}
              onClick={() => onOpenChange(false)}
            >
              Cancel
            </Button>
            <Button type="submit" disabled={saving || !principalId || !roleId}>
              {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              {saving ? 'Assigning...' : 'Assign role'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function ProjectAccessSelect({
  id,
  label,
  value,
  disabled,
  placeholder,
  options,
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  disabled: boolean;
  placeholder: string;
  options: { value: string; label: string }[];
  onChange: (value: string) => void;
}) {
  return (
    <div>
      <label
        htmlFor={id}
        className="mb-1.5 block text-sm font-medium text-slate-800"
      >
        {label}
      </label>
      <select
        id={id}
        value={value}
        disabled={disabled}
        onChange={(event) => onChange(event.target.value)}
        className="h-10 w-full rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-900 outline-none focus:border-orange-500 focus:ring-2 focus:ring-orange-200"
      >
        <option value="">{placeholder}</option>
        {options.map((option) => (
          <option key={option.value} value={option.value}>
            {option.label}
          </option>
        ))}
      </select>
    </div>
  );
}
