import { type FormEvent, useEffect, useState } from 'react';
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
import type User from '../../../models/User';

interface EditPlatformUserDialogProps {
  open: boolean;
  user: User | null;
  onOpenChange(open: boolean): void;
  onSave(
    changes: Pick<User, 'display_name' | 'email' | 'job_title'>
  ): Promise<void>;
}

export default function EditPlatformUserDialog({
  open,
  user,
  onOpenChange,
  onSave,
}: EditPlatformUserDialogProps) {
  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [jobTitle, setJobTitle] = useState('');
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (open && user) {
      setDisplayName(user.display_name ?? '');
      setEmail(user.email ?? '');
      setJobTitle(user.job_title ?? '');
    }
  }, [open, user]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!displayName.trim() || !email.trim()) {
      toast.error('Name and email are required.');
      return;
    }

    setSaving(true);
    try {
      await onSave({
        display_name: displayName.trim(),
        email: email.trim(),
        job_title: jobTitle.trim() || null,
      });
      onOpenChange(false);
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>Edit Principal</DialogTitle>
          <DialogDescription>
            Update the selected human principal. Role assignments remain on the
            Access Assignments screen.
          </DialogDescription>
        </DialogHeader>
        <form className="space-y-4" onSubmit={submit}>
          <Field
            id="edit-platform-user-name"
            label="Name"
            value={displayName}
            onChange={setDisplayName}
          />
          <Field
            id="edit-platform-user-email"
            label="Email"
            type="email"
            value={email}
            onChange={setEmail}
          />
          <Field
            id="edit-platform-user-job-title"
            label="Job title"
            value={jobTitle}
            onChange={setJobTitle}
          />
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={saving}
              onClick={() => onOpenChange(false)}
            >
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              {saving ? <Loader2 className="animate-spin" /> : null}
              {saving ? 'Saving...' : 'Save Changes'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function Field({
  id,
  label,
  value,
  type = 'text',
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  type?: 'text' | 'email';
  onChange(value: string): void;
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
        type={type}
        value={value}
        onChange={(event) => onChange(event.target.value)}
        className="h-10 w-full rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-900 outline-none transition focus:border-orange-500 focus:ring-2 focus:ring-orange-200"
      />
    </div>
  );
}
