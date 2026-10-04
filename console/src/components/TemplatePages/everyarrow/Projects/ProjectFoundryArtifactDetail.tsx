import { Download, Loader2, Lock } from 'lucide-react';
import { useFoundryProjectArtifact } from '../../../../hooks/useFoundryConsole';
import { foundryArtifactLabel } from '../../../../projects/projectFoundryArtifacts';

interface ProjectFoundryArtifactDetailProps {
  projectId: string;
  artifactId: string;
  surfaceId: string | undefined;
}

const renderStructuredValue = (value: unknown) =>
  typeof value === 'string' ? value : JSON.stringify(value, null, 2);

export default function ProjectFoundryArtifactDetail({
  projectId,
  artifactId,
  surfaceId,
}: ProjectFoundryArtifactDetailProps) {
  const {
    data: artifact,
    error,
    isLoading,
  } = useFoundryProjectArtifact(projectId, artifactId, surfaceId);

  if (isLoading) {
    return (
      <div className="flex items-center gap-2 p-8 text-sm text-slate-600">
        <Loader2 className="h-4 w-4 animate-spin" /> Loading the selected
        artifact version...
      </div>
    );
  }
  if (error || !artifact) {
    return (
      <div className="m-5 rounded-lg border border-rose-200 bg-rose-50 p-5 text-rose-900">
        <h2 className="font-semibold">Artifact could not be loaded</h2>
        <p className="mt-1 text-sm">
          {error?.message || 'Artifact not found.'}
        </p>
      </div>
    );
  }

  const downloadContent = () => {
    if (artifact.content === null) {
      return;
    }
    const content = renderStructuredValue(artifact.content);
    const blob = new Blob([content], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = `${artifact.artifact_type}-v${artifact.version_number}.json`;
    anchor.click();
    URL.revokeObjectURL(url);
  };

  return (
    <section className="space-y-5 p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <Lock className="h-4 w-4 text-slate-500" />
            <h2 className="text-lg font-semibold capitalize text-slate-950">
              {foundryArtifactLabel(artifact)}
            </h2>
          </div>
          <p className="mt-1 text-sm text-slate-600">
            Immutable deployment history; this version cannot be edited or
            overwritten.
          </p>
        </div>
        <button
          type="button"
          disabled={artifact.content === null}
          onClick={downloadContent}
          className="flex items-center gap-2 rounded-md border border-slate-300 px-3 py-2 text-sm font-medium hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-50"
        >
          <Download className="h-4 w-4" /> Download content
        </button>
      </div>

      <dl className="grid gap-3 rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm md:grid-cols-2">
        <ArtifactField label="State" value={artifact.lifecycle_state} />
        <ArtifactField label="Producer" value={artifact.producer} />
        <ArtifactField label="SHA-256" value={artifact.content_sha256} mono />
        <ArtifactField
          label="Storage reference"
          value={artifact.storage_reference}
          mono
        />
        <ArtifactField label="Created" value={artifact.created_at} />
        <ArtifactField label="Updated" value={artifact.updated_at} />
      </dl>

      <ArtifactJson label="Provenance" value={artifact.provenance} />
      <ArtifactJson label="Metadata" value={artifact.metadata} />

      <div className="overflow-hidden rounded-lg border border-slate-200">
        <div className="border-b border-slate-200 bg-slate-50 px-4 py-3">
          <h3 className="font-medium text-slate-950">Version content</h3>
          <p className="mt-1 text-xs text-slate-600">
            Loaded by the explicit artifact-detail request, never by the list.
          </p>
        </div>
        {artifact.content === null ? (
          <p className="p-4 text-sm text-slate-600">
            Content is stored externally at{' '}
            {artifact.storage_reference || 'an unavailable reference'}.
          </p>
        ) : (
          <pre className="max-h-[60vh] overflow-auto bg-slate-950 p-4 text-xs leading-5 text-slate-100">
            <code>{renderStructuredValue(artifact.content)}</code>
          </pre>
        )}
      </div>
    </section>
  );
}

function ArtifactField({
  label,
  value,
  mono = false,
}: {
  label: string;
  value: string | null;
  mono?: boolean;
}) {
  return (
    <div>
      <dt className="text-xs uppercase tracking-wide text-slate-500">
        {label}
      </dt>
      <dd
        className={`mt-1 break-all text-slate-900 ${mono ? 'font-mono text-xs' : ''}`}
      >
        {value || 'Not provided'}
      </dd>
    </div>
  );
}

function ArtifactJson({ label, value }: { label: string; value: unknown }) {
  return (
    <div className="rounded-lg border border-slate-200 p-4">
      <h3 className="text-sm font-medium text-slate-950">{label}</h3>
      <pre className="mt-2 overflow-auto whitespace-pre-wrap text-xs text-slate-700">
        {value === null ? 'Not provided' : renderStructuredValue(value)}
      </pre>
    </div>
  );
}
