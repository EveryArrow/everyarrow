import { useState } from 'react';
import { Loader2, Play, RefreshCw } from 'lucide-react';
import { toast } from 'sonner';
import {
  generateFoundryApi,
  type FoundryEndpoint,
  type FoundryProjectDetail,
} from '../../../../hooks/useFoundryConsole';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';

interface ProjectFoundryServicesProps {
  project: FoundryProjectDetail | undefined;
  endpoints: FoundryEndpoint[];
  loading: boolean;
  error?: Error;
  readOnly: boolean;
  onOpenEndpoint: (endpointId: string) => void;
  onRefresh: () => Promise<unknown>;
}

export default function ProjectFoundryServices({
  project,
  endpoints,
  loading,
  error,
  readOnly,
  onOpenEndpoint,
  onRefresh,
}: ProjectFoundryServicesProps) {
  const [generating, setGenerating] = useState(false);
  const generationInProgress =
    project?.status === 'created' || project?.status === 'generating';

  const handleGenerate = async () => {
    if (!project || readOnly) {
      return;
    }
    setGenerating(true);
    try {
      await generateFoundryApi(project.id, project.surface_id);
      await onRefresh();
      toast.success(`Foundry generation started for ${project.name}.`);
    } catch (generationError) {
      toast.error(
        generationError instanceof Error
          ? generationError.message
          : 'Foundry generation failed.'
      );
    } finally {
      setGenerating(false);
    }
  };

  return (
    <section className="space-y-5 p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-lg font-semibold text-slate-950">
            Services / Endpoints
          </h2>
          <p className="mt-1 text-sm text-slate-600">
            Canonical Foundry HTTP services owned by this project.
          </p>
        </div>
        {project && (
          <span className="rounded-full bg-slate-100 px-3 py-1 text-xs font-semibold uppercase text-slate-700">
            {project.status}
          </span>
        )}
      </div>

      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Foundry services</div>
            <div className="text-xs text-slate-300">
              Generate and inspect project-owned endpoints
            </div>
          </div>
        }
      >
        <WorkspaceToolbarButton
          tone="primary"
          onClick={handleGenerate}
          disabled={readOnly || !project || generating || generationInProgress}
          title={
            readOnly
              ? 'Archived projects are read only.'
              : !project
                ? 'This project does not have a Foundry generation profile.'
                : undefined
          }
        >
          {generationInProgress ? (
            <RefreshCw className="h-4 w-4" />
          ) : (
            <Play className="h-4 w-4" />
          )}
          {generationInProgress ? 'Generation running' : 'Generate'}
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>

      {generationInProgress && (
        <div className="flex items-start gap-3 rounded-lg border border-amber-200 bg-amber-50 p-4 text-amber-950">
          <Loader2 className="mt-0.5 h-5 w-5 animate-spin" />
          <div>
            <p className="font-medium">Foundry is generating this project</p>
            <p className="mt-1 text-sm">
              {project?.status_detail ||
                'Endpoint and deployment-artifact metadata will refresh automatically.'}
            </p>
          </div>
        </div>
      )}

      {(error || project?.status === 'error') && (
        <div className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-rose-900">
          <p className="font-medium">Foundry service unavailable</p>
          <p className="mt-1 text-sm">
            {error?.message ||
              project?.status_detail ||
              'Foundry reported an error.'}
          </p>
        </div>
      )}

      {loading ? (
        <div className="flex items-center gap-2 py-8 text-sm text-slate-600">
          <Loader2 className="h-4 w-4 animate-spin" /> Loading endpoints...
        </div>
      ) : endpoints.length === 0 ? (
        <div className="rounded-lg border border-dashed border-slate-300 p-6 text-sm text-slate-600">
          No Foundry endpoints are available for this project.
        </div>
      ) : (
        <div className="overflow-x-auto rounded-lg border border-slate-200">
          <table className="min-w-full divide-y divide-slate-200 text-sm">
            <thead className="bg-slate-50 text-left text-xs uppercase tracking-wide text-slate-600">
              <tr>
                <th className="px-4 py-3">Method</th>
                <th className="px-4 py-3">Route</th>
                <th className="px-4 py-3">Function</th>
                <th className="px-4 py-3">Service type</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 bg-white">
              {endpoints.map((endpoint) => (
                <tr
                  key={endpoint.id}
                  className="cursor-pointer hover:bg-orange-50"
                  onClick={() => onOpenEndpoint(endpoint.id)}
                >
                  <td className="px-4 py-3 font-semibold text-blue-700">
                    {endpoint.http_method}
                  </td>
                  <td className="px-4 py-3 font-mono text-xs">
                    {endpoint.route_path}
                  </td>
                  <td className="px-4 py-3">
                    {endpoint.schema_name}.{endpoint.db_function}
                  </td>
                  <td className="px-4 py-3 font-mono text-xs text-slate-600">
                    {endpoint.service_type}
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
