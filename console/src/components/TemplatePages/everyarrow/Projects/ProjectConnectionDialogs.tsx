import { Button } from '../../../button';
import { Input } from '../../../input';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../../dialog';
import type CustomerServer from '../../../../models/everyarrow/CustomerServer';
import type { CopyReplacementField } from '../../../../projects/projectConnectionTypes';
import ProjectConnectionCopyForm from './ProjectConnectionCopyForm';

interface AssociateConnectionDialogProps {
  open: boolean;
  connections: CustomerServer[];
  selectedId: number | null;
  saving: boolean;
  onOpenChange: (open: boolean) => void;
  onSelect: (id: number | null) => void;
  onAssociate: () => void;
}

export function AssociateConnectionDialog({
  open,
  connections,
  selectedId,
  saving,
  onOpenChange,
  onSelect,
  onAssociate,
}: AssociateConnectionDialogProps) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Associate an existing connection</DialogTitle>
          <DialogDescription>
            This reuses the customer connection. It does not duplicate or move
            its credentials.
          </DialogDescription>
        </DialogHeader>
        <label className="space-y-2 text-sm font-medium text-slate-800">
          Connection
          <select
            aria-label="Connection to associate"
            value={selectedId ?? ''}
            onChange={(event) =>
              onSelect(event.target.value ? Number(event.target.value) : null)
            }
            className="w-full rounded-md border border-slate-300 bg-white px-3 py-2"
          >
            <option value="">Select a connection</option>
            {connections.map((connection) => (
              <option key={connection.id} value={connection.id}>
                {connection.name} ({connection.server_type})
              </option>
            ))}
          </select>
        </label>
        {connections.length === 0 && (
          <p className="text-sm text-slate-500">
            Every customer connection is already associated with this project.
          </p>
        )}
        <DialogFooter>
          <Button
            variant="outline"
            disabled={saving}
            onClick={() => onOpenChange(false)}
          >
            Cancel
          </Button>
          <Button disabled={saving || selectedId == null} onClick={onAssociate}>
            {saving ? 'Associating...' : 'Associate'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

interface CopyConnectionDialogProps {
  open: boolean;
  sourceName: string;
  name: string;
  fields: CopyReplacementField[];
  replacements: Record<string, string>;
  saving: boolean;
  onOpenChange: (open: boolean) => void;
  onNameChange: (name: string) => void;
  onReplacementChange: (key: string, value: string) => void;
  onCopy: () => void;
}

export function CopyConnectionDialog({
  open,
  sourceName,
  name,
  fields,
  replacements,
  saving,
  onOpenChange,
  onNameChange,
  onReplacementChange,
  onCopy,
}: CopyConnectionDialogProps) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[85vh] overflow-y-auto sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>Copy {sourceName}</DialogTitle>
          <DialogDescription>
            Create a distinct connection and associate it with this project.
          </DialogDescription>
        </DialogHeader>
        <label className="block space-y-1.5 text-sm">
          <span className="font-medium text-slate-800">
            New connection name
          </span>
          <Input
            value={name}
            onChange={(event) => onNameChange(event.target.value)}
          />
        </label>
        <ProjectConnectionCopyForm
          fields={fields}
          values={replacements}
          onChange={onReplacementChange}
        />
        <DialogFooter>
          <Button
            variant="outline"
            disabled={saving}
            onClick={() => onOpenChange(false)}
          >
            Cancel
          </Button>
          <Button
            disabled={saving || !name.trim() || fields.length === 0}
            onClick={onCopy}
          >
            {saving ? 'Copying...' : 'Copy and associate'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
