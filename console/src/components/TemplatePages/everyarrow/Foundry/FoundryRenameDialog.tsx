import { useEffect, useRef, useState } from 'react';
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogDescription } from '../../../dialog';
import { Button } from '../../../button';
import { confirmFoundryRename, previewFoundryRename, type RenamePreview, type RenameTarget } from './foundryRename';

export function FoundryRenameDialog({ target, onClose, onSaved }: {
  target: RenameTarget; onClose: () => void; onSaved: () => void;
}) {
  const [description, setDescription] = useState(target.description ?? '');
  const [name, setName] = useState(target.name);
  const [preview, setPreview] = useState<RenamePreview>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const noButton = useRef<HTMLButtonElement>(null);
  useEffect(() => { if (preview) noButton.current?.focus(); }, [preview]);

  const review = async () => {
    setBusy(true); setError('');
    try { setPreview(await previewFoundryRename(target, name)); }
    catch (cause) { setError(cause instanceof Error ? cause.message : 'Unable to review rename.'); }
    finally { setBusy(false); }
  };
  const save = async () => {
    if (!preview) return;
    setBusy(true); setError('');
    try { await confirmFoundryRename(target, preview, target.surfaceId ? description : undefined); onSaved(); onClose(); }
    catch (cause) {
      setPreview(undefined);
      setError(cause instanceof Error ? cause.message : 'Rename failed.');
    } finally { setBusy(false); }
  };
  return <Dialog open onOpenChange={open => { if (!open && !busy) onClose(); }}>
    <DialogContent>
      <DialogHeader>
        <DialogTitle>{preview ? 'Are you sure?' : target.surfaceId ? 'Edit API surface' : 'Rename project'}</DialogTitle>
        <DialogDescription>{preview
          ? `Rename “${preview.old_name}” to “${preview.name}”?${preview.route_changes.length
            ? ' Published URLs change when you regenerate the API. Existing callers will need updating.' : ''}`
          : 'Enter the new name to review any route changes.'}</DialogDescription>
      </DialogHeader>
      {error && <p role="alert">{error}</p>}
      {preview ? <>
        <div className="max-h-64 overflow-auto space-y-3">
          {preview.route_changes.map(change => <div key={`${change.method} ${change.old_url}`} className="text-sm break-all">
            <div>{change.method} — Current: <code>{change.old_url}</code></div>
            <div>New: <code>{change.new_url}</code></div>
          </div>)}
          {!preview.route_changes.length && <p>No published URLs will change.</p>}
        </div>
        <div className="flex justify-end gap-3">
          <Button type="button" variant="outline" disabled={busy} onClick={save}>Yes</Button>
          <Button ref={noButton} type="button" disabled={busy} onClick={onClose}
            className="focus:ring-2 focus:ring-orange-500">No</Button>
        </div>
      </> : <form onSubmit={event => { event.preventDefault(); void review(); }}>
        <label className="block">Name<input autoFocus value={name} onChange={event => setName(event.target.value)}
          className="block w-full border rounded px-3 py-2" /></label>
        {target.surfaceId && <label className="block mt-3">Description<textarea value={description}
          onChange={event => setDescription(event.target.value)} rows={4} className="block w-full border rounded px-3 py-2" /></label>}
        <div className="flex justify-end gap-3 mt-4">
          <Button type="button" variant="outline" disabled={busy} onClick={onClose}>Cancel</Button>
          <Button type="submit" disabled={busy || !name.trim() || (name.trim() === target.name && (!target.surfaceId || description === (target.description ?? '')))}>Review change</Button>
        </div>
      </form>}
    </DialogContent>
  </Dialog>;
}
