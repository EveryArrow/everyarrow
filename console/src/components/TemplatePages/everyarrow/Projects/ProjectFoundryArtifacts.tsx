import { Loader2 } from 'lucide-react';
import {
  foundryArtifactLabel,
  sortFoundryArtifactsNewestFirst,
  type FoundryArtifactSummary,
} from '../../../../projects/projectFoundryArtifacts';

interface ProjectFoundryArtifactsProps {
  artifacts: FoundryArtifactSummary[];
  loading: boolean;
  error?: Error;
  onOpen: (artifactId: string) => void;
}

const formatTimestamp = (value: string) =>
  new Intl.DateTimeFormat(undefined, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(new Date(value));

export default function ProjectFoundryArtifacts({
  artifacts,
  loading,
  error,
  onOpen,
}: ProjectFoundryArtifactsProps) {
  const orderedArtifacts = sortFoundryArtifactsNewestFirst(artifacts);

  return (
    <section className="space-y-5 p-5">
      <div>
        <h2 className="text-lg font-semibold text-slate-950">
          Deployment artifacts
        </h2>
        <p className="mt-1 text-sm text-slate-600">
          Immutable Foundry output history. Content is loaded only when a
          version is opened.
        </p>
      </div>

      {error && (
        <div className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-900">
          {error.message}
        </div>
      )}

      {loading ? (
        <div className="flex items-center gap-2 py-8 text-sm text-slate-600">
          <Loader2 className="h-4 w-4 animate-spin" /> Loading artifact
          history...
        </div>
      ) : orderedArtifacts.length === 0 ? (
        <div className="rounded-lg border border-dashed border-slate-300 p-6 text-sm text-slate-600">
          No deployment artifacts have been generated for this project.
        </div>
      ) : (
        <div className="overflow-x-auto rounded-lg border border-slate-200">
          <table className="min-w-full divide-y divide-slate-200 text-sm">
            <thead className="bg-slate-50 text-left text-xs uppercase tracking-wide text-slate-600">
              <tr>
                <th className="px-4 py-3">Artifact</th>
                <th className="px-4 py-3">State</th>
                <th className="px-4 py-3">Producer</th>
                <th className="px-4 py-3">SHA-256</th>
                <th className="px-4 py-3">Created</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 bg-white">
              {orderedArtifacts.map((artifact) => (
                <tr
                  key={artifact.id}
                  className="cursor-pointer hover:bg-orange-50"
                  onClick={() => onOpen(artifact.id)}
                >
                  <td className="px-4 py-3 font-medium capitalize text-slate-950">
                    {foundryArtifactLabel(artifact)}
                  </td>
                  <td className="px-4 py-3">{artifact.lifecycle_state}</td>
                  <td className="px-4 py-3">
                    {artifact.producer || 'Unknown'}
                  </td>
                  <td className="max-w-56 truncate px-4 py-3 font-mono text-xs text-slate-600">
                    {artifact.content_sha256 || 'External content'}
                  </td>
                  <td className="whitespace-nowrap px-4 py-3 text-slate-600">
                    {formatTimestamp(artifact.created_at)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
