import { FormEvent, useEffect, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '../../button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../dialog';
import {
  emptyPlatformUserDraft,
  PlatformUserDraft,
  PlatformUserDraftErrors,
  PlatformUserDraftField,
  validatePlatformUserDraft,
} from '../../../models/PlatformUser';
import User from '../../../models/User';
import { createPlatformUser } from '../../../services/platformUsers';

interface CreatePlatformUserDialogProps {
  open: boolean;
  existingUsers: User[];
  onOpenChange: (open: boolean) => void;
  onCreated: () => Promise<unknown> | unknown;
}

export default function CreatePlatformUserDialog({
  open,
  existingUsers,
  onOpenChange,
  onCreated,
}: CreatePlatformUserDialogProps) {
  const [draft, setDraft] = useState<PlatformUserDraft>(
    emptyPlatformUserDraft
  );
  const [errors, setErrors] = useState<PlatformUserDraftErrors>({});
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    if (!open) {
      setDraft(emptyPlatformUserDraft());
      setErrors({});
      setIsSubmitting(false);
    }
  }, [open]);

  const updateField = (field: PlatformUserDraftField, value: string) => {
    setDraft((current) => ({ ...current, [field]: value }));
    setErrors((current) => ({ ...current, [field]: undefined }));
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const validation = validatePlatformUserDraft(draft, existingUsers);

    if (!validation.success) {
      setErrors(validation.errors);
      return;
    }

    setIsSubmitting(true);
    try {
      await createPlatformUser(validation.params);
      await onCreated();
      toast.success(`Principal ${validation.params.email} created.`);
      onOpenChange(false);
    } catch (error) {
      const message =
        error instanceof Error ? error.message : 'Principal creation failed.';
      toast.error(message);
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>Add Principal</DialogTitle>
          <DialogDescription>
            Create a human principal in your customer account. Access can be
            assigned from Access Assignments.
          </DialogDescription>
        </DialogHeader>

        <form className="space-y-5" onSubmit={submit}>
          <FormField
            id="platform-user-name"
            label="Name"
            value={draft.displayName}
            error={errors.displayName}
            autoComplete="name"
            autoFocus
            onChange={(value) => updateField('displayName', value)}
          />
          <FormField
            id="platform-user-email"
            label="Email"
            type="email"
            value={draft.email}
            error={errors.email}
            autoComplete="email"
            help="This email identifies the user when they sign in through Keycloak."
            onChange={(value) => updateField('email', value)}
          />
          <FormField
            id="platform-user-job-title"
            label="Job title"
            value={draft.jobTitle}
            error={errors.jobTitle}
            autoComplete="organization-title"
            optional
            onChange={(value) => updateField('jobTitle', value)}
          />

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={isSubmitting}
              onClick={() => onOpenChange(false)}
            >
              Cancel
            </Button>
            <Button type="submit" disabled={isSubmitting}>
              {isSubmitting && <Loader2 className="animate-spin" />}
              {isSubmitting ? 'Creating...' : 'Create Principal'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function FormField({
  id,
  label,
  value,
  error,
  help,
  optional = false,
  type = 'text',
  onChange,
  ...inputProps
}: {
  id: string;
  label: string;
  value: string;
  error?: string | undefined;
  help?: string | undefined;
  optional?: boolean;
  type?: 'text' | 'email';
  onChange: (value: string) => void;
} & Pick<
  React.InputHTMLAttributes<HTMLInputElement>,
  'autoComplete' | 'autoFocus'
>) {
  const descriptionId = error
    ? `${id}-error`
    : help
      ? `${id}-help`
      : undefined;

  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium text-slate-800">
        {label}
        {optional && (
          <span className="ml-1 font-normal text-slate-500">(optional)</span>
        )}
      </label>
      <input
        {...inputProps}
        id={id}
        type={type}
        value={value}
        aria-invalid={error != null}
        aria-describedby={descriptionId}
        onChange={(event) => onChange(event.target.value)}
        className="h-10 w-full rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-900 outline-none transition focus:border-orange-500 focus:ring-2 focus:ring-orange-200 aria-[invalid=true]:border-red-500 aria-[invalid=true]:focus:ring-red-200"
      />
      {error ? (
        <p id={`${id}-error`} className="mt-1.5 text-sm text-red-600">
          {error}
        </p>
      ) : help ? (
        <p id={`${id}-help`} className="mt-1.5 text-sm text-slate-500">
          {help}
        </p>
      ) : null}
    </div>
  );
}
