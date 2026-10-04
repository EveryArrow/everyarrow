import { FormEvent, useEffect, useState } from 'react';
import { Check, Copy, Loader2 } from 'lucide-react';
import { Button } from '../../../button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../../dialog';
import {
  hideIssuedCredential,
  revealIssuedCredential,
} from '../../../../projects/projectAccessService';
import type {
  CredentialIssuanceState,
  IssuedProjectCredential,
  ProjectAccessPrincipal,
  ProjectCredentialMetadata,
} from '../../../../projects/projectAccessTypes';

interface ProjectCredentialDialogProps {
  open: boolean;
  principal: ProjectAccessPrincipal | null;
  replacing: ProjectCredentialMetadata | null;
  onOpenChange: (open: boolean) => void;
  onIssue: (
    principalId: string,
    name: string
  ) => Promise<IssuedProjectCredential>;
  onRevokeReplaced: (credentialId: string) => Promise<void>;
}

export default function ProjectCredentialDialog({
  open,
  principal,
  replacing,
  onOpenChange,
  onIssue,
  onRevokeReplaced,
}: ProjectCredentialDialogProps) {
  const [name, setName] = useState('');
  const [issuance, setIssuance] =
    useState<CredentialIssuanceState>(hideIssuedCredential);
  const [saving, setSaving] = useState(false);
  const [copied, setCopied] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (open) {
      setName(replacing ? `${replacing.name} replacement` : 'Project API Key');
      return;
    }
    setName('');
    setIssuance(hideIssuedCredential());
    setSaving(false);
    setCopied(false);
    setError(null);
  }, [open, replacing]);

  const close = () => {
    if (!saving) onOpenChange(false);
  };

  const issue = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!principal || !name.trim()) return;
    setSaving(true);
    setError(null);
    try {
      setIssuance(
        revealIssuedCredential(await onIssue(principal.principal_id, name))
      );
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : 'The credential could not be issued.'
      );
    } finally {
      setSaving(false);
    }
  };

  const finishRotation = async () => {
    if (!replacing) return;
    setSaving(true);
    setError(null);
    try {
      await onRevokeReplaced(replacing.credential_id);
      onOpenChange(false);
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : 'The replacement was created, but the old credential could not be revoked.'
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={(next) => !next && close()}>
      <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>
            {replacing ? 'Rotate principal API key' : 'Issue principal API key'}
          </DialogTitle>
          <DialogDescription>
            Security owns this individualized credential. It is not a project
            key. The secret is shown once and is cleared when this dialog
            closes.
          </DialogDescription>
        </DialogHeader>
        {issuance.phase === 'hidden' ? (
          <form className="space-y-5" onSubmit={issue}>
            <div className="rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-700">
              Principal:{' '}
              <span className="font-semibold text-slate-900">
                {principal?.display_name || 'None selected'}
              </span>
            </div>
            <div>
              <label
                htmlFor="project-credential-name"
                className="mb-1.5 block text-sm font-medium text-slate-800"
              >
                Credential name
              </label>
              <input
                id="project-credential-name"
                value={name}
                maxLength={120}
                disabled={saving}
                autoFocus
                onChange={(event) => {
                  setName(event.target.value);
                  setError(null);
                }}
                className="h-10 w-full rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-900 outline-none focus:border-orange-500 focus:ring-2 focus:ring-orange-200"
              />
            </div>
            {error ? <ProjectCredentialError message={error} /> : null}
            <DialogFooter>
              <Button
                type="button"
                variant="outline"
                disabled={saving}
                onClick={close}
              >
                Cancel
              </Button>
              <Button
                type="submit"
                disabled={saving || !principal || !name.trim()}
              >
                {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
                {saving
                  ? 'Issuing...'
                  : replacing
                    ? 'Issue replacement'
                    : 'Issue key'}
              </Button>
            </DialogFooter>
          </form>
        ) : (
          <div className="space-y-5">
            <div className="rounded-md border border-amber-300 bg-amber-50 p-4">
              <div className="text-sm font-semibold text-amber-950">
                Copy this key now
              </div>
              <p className="mt-1 text-sm text-amber-900">
                It cannot be displayed again after this dialog closes.
              </p>
              <div className="mt-3 flex items-start gap-2">
                <code className="min-w-0 flex-1 break-all rounded bg-white p-3 text-xs text-slate-900">
                  {issuance.credential.secret}
                </code>
                <Button
                  type="button"
                  variant="outline"
                  aria-label="Copy API key"
                  onClick={async () => {
                    await navigator.clipboard.writeText(
                      issuance.credential.secret
                    );
                    setCopied(true);
                  }}
                >
                  {copied ? (
                    <Check className="h-4 w-4" />
                  ) : (
                    <Copy className="h-4 w-4" />
                  )}
                  {copied ? 'Copied' : 'Copy'}
                </Button>
              </div>
            </div>
            {replacing ? (
              <p className="text-sm text-slate-600">
                The existing key remains active until you confirm the new key is
                saved. Finishing rotation will revoke {replacing.name}.
              </p>
            ) : null}
            {error ? <ProjectCredentialError message={error} /> : null}
            <DialogFooter>
              <Button
                type="button"
                variant="outline"
                disabled={saving}
                onClick={close}
              >
                {replacing ? 'Keep old key active' : 'Close'}
              </Button>
              {replacing ? (
                <Button
                  type="button"
                  disabled={saving}
                  onClick={() => void finishRotation()}
                >
                  {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
                  {saving ? 'Revoking old key...' : 'Saved — finish rotation'}
                </Button>
              ) : null}
            </DialogFooter>
          </div>
        )}
      </DialogContent>
    </Dialog>
  );
}

function ProjectCredentialError({ message }: { message: string }) {
  return (
    <div
      role="alert"
      className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700"
    >
      {message}
    </div>
  );
}
