import { FormEvent, useEffect, useMemo, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { Button } from '../../button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../dialog';
import { Role, RoleTemplate } from '../../../models/everyarrow/Role';
import {
  emptyRoleDraft,
  RoleDraft,
  RoleDraftErrors,
  roleAccessSummary,
  validateRoleDraft,
} from '../../../services/roleManagement';

export type RoleDialogMode = 'create' | 'edit';

interface RoleDialogProps {
  open: boolean;
  mode: RoleDialogMode;
  role: Role | null;
  templates: RoleTemplate[];
  templatesLoading: boolean;
  onOpenChange: (open: boolean) => void;
  onSave: (draft: RoleDraft, template: RoleTemplate) => Promise<void>;
}

export async function submitRoleDialog(
  draft: RoleDraft,
  template: RoleTemplate,
  onSave: RoleDialogProps['onSave'],
  onOpenChange: RoleDialogProps['onOpenChange']
): Promise<string | null> {
  try {
    await onSave(draft, template);
    onOpenChange(false);
    return null;
  } catch (error) {
    return error instanceof Error
      ? error.message
      : 'The role could not be saved.';
  }
}

export default function RoleDialog({
  open,
  mode,
  role,
  templates,
  templatesLoading,
  onOpenChange,
  onSave,
}: RoleDialogProps) {
  const [draft, setDraft] = useState<RoleDraft>(emptyRoleDraft);
  const [errors, setErrors] = useState<RoleDraftErrors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const selectedTemplate = useMemo(
    () => templates.find((template) => template.id === draft.templateId),
    [draft.templateId, templates]
  );

  useEffect(() => {
    if (!open) {
      setDraft(emptyRoleDraft());
      setErrors({});
      setSubmitError(null);
      setIsSubmitting(false);
      return;
    }

    if (mode === 'edit' && role) {
      setDraft({
        templateId: role.role_template_id || '',
        roleName: role.role_name,
        roleDescription: role.role_description || '',
      });
    } else {
      setDraft(emptyRoleDraft());
    }
    setErrors({});
    setSubmitError(null);
  }, [mode, open, role]);

  const updateDraft = (field: keyof RoleDraft, value: string) => {
    setDraft((current) => ({ ...current, [field]: value }));
    setErrors((current) => {
      const next = { ...current };
      delete next[field];
      return next;
    });
    setSubmitError(null);
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const validation = validateRoleDraft(draft, selectedTemplate);
    if (Object.keys(validation).length > 0 || !selectedTemplate) {
      setErrors(validation);
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);
    const saveError = await submitRoleDialog(
      draft,
      selectedTemplate,
      onSave,
      onOpenChange
    );
    setSubmitError(saveError);
    setIsSubmitting(false);
  };

  const handleOpenChange = (nextOpen: boolean) => {
    if (!isSubmitting) {
      onOpenChange(nextOpen);
    }
  };

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>
            {mode === 'create' ? 'Create Role' : 'Edit Role'}
          </DialogTitle>
          <DialogDescription>
            {mode === 'create'
              ? 'Choose an access template. EveryArrow applies its scope and system defaults.'
              : 'Change only the fields permitted by this role template.'}
          </DialogDescription>
        </DialogHeader>

        <form className="space-y-5" onSubmit={submit}>
          <RoleFormFields
            mode={mode}
            draft={draft}
            errors={errors}
            templates={templates}
            selectedTemplate={selectedTemplate}
            templatesLoading={templatesLoading}
            disabled={isSubmitting}
            onChange={updateDraft}
          />

          {submitError ? (
            <div
              role="alert"
              className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700"
            >
              {submitError}
            </div>
          ) : null}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={isSubmitting}
              onClick={() => handleOpenChange(false)}
            >
              Cancel
            </Button>
            <Button
              type="submit"
              disabled={isSubmitting || templatesLoading || !selectedTemplate}
            >
              {isSubmitting ? <Loader2 className="animate-spin" /> : null}
              {isSubmitting
                ? 'Saving...'
                : mode === 'create'
                  ? 'Create Role'
                  : 'Save Changes'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

export function RoleFormFields({
  mode,
  draft,
  errors,
  templates,
  selectedTemplate,
  templatesLoading,
  disabled,
  onChange,
}: {
  mode: RoleDialogMode;
  draft: RoleDraft;
  errors: RoleDraftErrors;
  templates: RoleTemplate[];
  selectedTemplate: RoleTemplate | undefined;
  templatesLoading: boolean;
  disabled: boolean;
  onChange: (field: keyof RoleDraft, value: string) => void;
}) {
  const showEditableFields = selectedTemplate?.mutable_in_ux === true;

  return (
    <>
      <div>
        <label
          htmlFor="role-template"
          className="mb-1.5 block text-sm font-medium text-slate-800"
        >
          Role template
        </label>
        {mode === 'create' ? (
          <select
            id="role-template"
            value={draft.templateId}
            disabled={disabled || templatesLoading}
            aria-invalid={errors.templateId != null}
            aria-describedby={
              errors.templateId ? 'role-template-error' : undefined
            }
            autoFocus
            onChange={(event) => onChange('templateId', event.target.value)}
            className="h-10 w-full rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-900 outline-none transition focus:border-orange-500 focus:ring-2 focus:ring-orange-200 aria-[invalid=true]:border-red-500"
          >
            <option value="">
              {templatesLoading ? 'Loading templates...' : 'Choose a template'}
            </option>
            {templates.map((template) => (
              <option key={template.id} value={template.id}>
                {template.display_name}
              </option>
            ))}
          </select>
        ) : (
          <div className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm font-medium text-slate-800">
            {selectedTemplate?.display_name || 'Role template'}
          </div>
        )}
        {errors.templateId ? (
          <p id="role-template-error" className="mt-1.5 text-sm text-red-600">
            {errors.templateId}
          </p>
        ) : null}
      </div>

      {selectedTemplate ? (
        <div className="rounded-md border border-orange-200 bg-orange-50 px-4 py-3">
          <div className="text-sm font-semibold text-slate-900">
            Access summary
          </div>
          <p className="mt-1 text-sm leading-6 text-slate-700">
            {roleAccessSummary(selectedTemplate)}
          </p>
        </div>
      ) : null}

      {showEditableFields ? (
        <>
          <RoleTextField
            id="role-name"
            label="Role name"
            value={draft.roleName}
            error={errors.roleName}
            maxLength={50}
            disabled={disabled}
            onChange={(value) => onChange('roleName', value)}
          />
          <div>
            <label
              htmlFor="role-description"
              className="mb-1.5 block text-sm font-medium text-slate-800"
            >
              Description{' '}
              <span className="font-normal text-slate-500">(optional)</span>
            </label>
            <textarea
              id="role-description"
              value={draft.roleDescription}
              maxLength={250}
              disabled={disabled}
              aria-invalid={errors.roleDescription != null}
              aria-describedby={
                errors.roleDescription ? 'role-description-error' : undefined
              }
              onChange={(event) =>
                onChange('roleDescription', event.target.value)
              }
              className="min-h-24 w-full rounded-md border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 outline-none transition focus:border-orange-500 focus:ring-2 focus:ring-orange-200 aria-[invalid=true]:border-red-500"
            />
            {errors.roleDescription ? (
              <p
                id="role-description-error"
                className="mt-1.5 text-sm text-red-600"
              >
                {errors.roleDescription}
              </p>
            ) : null}
          </div>
        </>
      ) : selectedTemplate ? (
        <p className="text-sm text-slate-500">
          This template uses a server-owned role name and description; there are
          no additional fields to configure.
        </p>
      ) : null}
    </>
  );
}

function RoleTextField({
  id,
  label,
  value,
  error,
  maxLength,
  disabled,
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  error: string | undefined;
  maxLength: number;
  disabled: boolean;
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
      <input
        id={id}
        value={value}
        maxLength={maxLength}
        disabled={disabled}
        aria-invalid={error != null}
        aria-describedby={error ? `${id}-error` : undefined}
        onChange={(event) => onChange(event.target.value)}
        className="h-10 w-full rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-900 outline-none transition focus:border-orange-500 focus:ring-2 focus:ring-orange-200 aria-[invalid=true]:border-red-500"
      />
      {error ? (
        <p id={`${id}-error`} className="mt-1.5 text-sm text-red-600">
          {error}
        </p>
      ) : null}
    </div>
  );
}
