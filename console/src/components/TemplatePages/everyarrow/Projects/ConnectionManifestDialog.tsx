import { useState } from 'react';
import { toast } from 'sonner';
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
  importConnectionManifest,
  parseConnectionManifest,
  type ConnectionManifest,
  type ConnectionManifestResult,
} from '../../../../projects/connectionManifestService';

interface ConnectionManifestDialogProps {
  open: boolean;
  projectId: string;
  onOpenChange: (open: boolean) => void;
  onImported: () => Promise<void>;
}

export default function ConnectionManifestDialog({
  open,
  projectId,
  onOpenChange,
  onImported,
}: ConnectionManifestDialogProps) {
  const [filename, setFilename] = useState('');
  const [manifest, setManifest] = useState<ConnectionManifest | null>(null);
  const [result, setResult] = useState<ConnectionManifestResult | null>(null);
  const [working, setWorking] = useState(false);

  const reset = () => {
    setFilename('');
    setManifest(null);
    setResult(null);
    setWorking(false);
  };

  const handleFile = async (file: File | undefined) => {
    if (!file) return;
    try {
      const parsed = parseConnectionManifest(await file.text());
      setFilename(file.name);
      setManifest(parsed);
      setResult(null);
    } catch (error) {
      setManifest(null);
      setResult(null);
      toast.error(
        error instanceof Error ? error.message : 'Unable to read manifest.'
      );
    }
  };

  const importManifest = async () => {
    if (!manifest) return;
    setWorking(true);
    try {
      const applied = await importConnectionManifest(projectId, manifest);
      setResult(applied);
      if (!applied.valid || !applied.applied) return;
      await onImported();
      toast.success(`Imported ${applied.connections.length} connection(s).`);
      onOpenChange(false);
      reset();
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Import failed.');
    } finally {
      setWorking(false);
    }
  };

  return (
    <Dialog
      open={open}
      onOpenChange={(nextOpen) => {
        onOpenChange(nextOpen);
        if (!nextOpen) reset();
      }}
    >
      <DialogContent className="max-h-[85vh] overflow-y-auto bg-white sm:max-w-3xl">
        <DialogHeader>
          <DialogTitle>Import connections</DialogTitle>
          <DialogDescription>
            Select a JSON connection file. EveryArrow checks the entire file
            before making changes and adds the connections to this project.
          </DialogDescription>
        </DialogHeader>

        <div className="space-y-4 py-2">
          <div className="flex flex-col gap-3 rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm text-slate-700 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <p className="font-medium text-slate-900">
                Connection file help
              </p>
              <p className="mt-1 text-slate-600">
                Download a sample file or visit the{' '}
                <a
                  className="font-medium text-orange-600 hover:text-orange-700 hover:underline"
                  href="https://docs.everyarrow.io/"
                  target="_blank"
                  rel="noreferrer"
                >
                  EveryArrow documentation
                </a>
                .
              </p>
            </div>
            <Button asChild size="sm" variant="outline">
              <a
                href="/examples/everyarrow-connections.sample.json"
                download="everyarrow-connections.sample.json"
              >
                Download sample
              </a>
            </Button>
          </div>

          <details className="rounded-lg border border-slate-200 bg-white p-4 text-sm text-slate-700">
            <summary className="cursor-pointer font-medium text-slate-900">
              View JSON import format
            </summary>
            <div className="mt-3 space-y-3">
              <pre className="overflow-x-auto rounded-md bg-slate-950 p-3 text-xs text-slate-100">{`{
  "schemaVersion": 1,
  "connections": [
    {
      "name": "Example PostgreSQL Source",
      "serverType": "PostgreSQL",
      "connectionDetails": {
        "host": "127.0.0.1",
        "port": 5432,
        "database": "example",
        "user": "example_user",
        "password": { "$env": "EA_EXAMPLE_DB_PASSWORD" }
      }
    }
  ]
}`}</pre>
              <ul className="list-disc space-y-1 pl-5 text-slate-600">
                <li>Use the property names shown by that server type.</li>
                <li>
                  Protected values use an environment reference and are
                  resolved inside Event Manager.
                </li>
                <li>
                  BigQuery datasets belong to resource mappings. Include only
                  the connection property names offered by the selected server
                  type.
                </li>
              </ul>
            </div>
          </details>

          <label className="block rounded-lg border border-dashed border-slate-300 p-4 text-sm text-slate-700">
            <span className="font-medium">Connection manifest</span>
            <input
              aria-label="Connection manifest file"
              className="mt-2 block w-full text-sm"
              type="file"
              accept="application/json,.json"
              disabled={working}
              onChange={(event) => void handleFile(event.target.files?.[0])}
            />
            {filename && (
              <span className="mt-2 block text-slate-500">{filename}</span>
            )}
          </label>

          {result && (
            <div className="space-y-3">
              <div
                className={`rounded-lg border px-4 py-3 text-sm ${
                  result.valid
                    ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
                    : 'border-rose-200 bg-rose-50 text-rose-900'
                }`}
              >
                {result.valid
                  ? 'Connections imported.'
                  : 'The file could not be imported. Nothing was changed.'}
              </div>
              {result.errors.length > 0 && (
                <ul className="list-disc space-y-1 pl-5 text-sm text-rose-800">
                  {result.errors.map((error) => (
                    <li key={error}>{error}</li>
                  ))}
                </ul>
              )}
              {result.connections.length > 0 && (
                <div className="overflow-x-auto rounded-lg border border-slate-200">
                  <table className="w-full text-left text-sm">
                    <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                      <tr>
                        <th className="px-3 py-2">Connection</th>
                        <th className="px-3 py-2">Server</th>
                        <th className="px-3 py-2">Connection action</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {result.connections.map((connection) => (
                        <tr key={connection.name}>
                          <td className="px-3 py-2 font-medium">
                            {connection.name}
                          </td>
                          <td className="px-3 py-2">{connection.serverType}</td>
                          <td className="px-3 py-2 capitalize">
                            {connection.action}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          )}
        </div>

        <DialogFooter>
          <Button
            variant="outline"
            disabled={working}
            onClick={() => onOpenChange(false)}
          >
            Cancel
          </Button>
          <Button
            disabled={!manifest || working}
            onClick={() => void importManifest()}
          >
            {working ? 'Importing…' : 'Import'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
