import { RefreshCw } from 'lucide-react';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import type {
  ProjectOrchestration,
  ProjectPipelineRecord,
} from '../../../../projects/projectDittoeTypes';

interface ProjectPipelinesCatalogProps {
  pipelines: ProjectPipelineRecord[];
  orchestrations: ProjectOrchestration[];
  loading: boolean;
  onRefresh: () => Promise<unknown>;
  onOpen: (orchestrationId: string, pipelineId: string) => void;
}

export default function ProjectPipelinesCatalog({
  pipelines,
  orchestrations,
  loading,
  onRefresh,
  onOpen,
}: ProjectPipelinesCatalogProps) {
  const orchestrationFor = (pipelineId: string) =>
    orchestrations.find((orchestration) =>
      orchestration.pipelineMetadataList?.some(
        (pipeline) => pipeline.id === pipelineId
      )
    );

  return (
    <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Project pipelines</div>
            <div className="text-xs text-slate-300">
              {loading ? 'Loading...' : `${pipelines.length} in project`}
            </div>
          </div>
        }
      >
        <WorkspaceToolbarButton
          onClick={() => void onRefresh()}
          disabled={loading}
        >
          <RefreshCw className="h-4 w-4" /> Refresh
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>
      <div className="divide-y divide-slate-100">
        {pipelines.map((pipeline) => {
          const orchestration = orchestrationFor(pipeline.id);
          return (
            <div
              key={pipeline.id}
              className="flex flex-wrap items-center justify-between gap-3 px-5 py-4"
            >
              <div>
                <div className="font-medium text-slate-900">
                  {pipeline.name || pipeline.pipeline_metadata.shortName}
                </div>
                <div className="text-xs text-slate-500">
                  {orchestration
                    ? `Orchestration: ${orchestration.name || orchestration.id}`
                    : 'Not currently mapped to an orchestration'}
                </div>
              </div>
              <button
                type="button"
                disabled={!orchestration}
                onClick={() =>
                  orchestration && onOpen(orchestration.id, pipeline.id)
                }
                className="rounded-md border border-slate-300 px-3 py-2 text-sm font-medium text-slate-700 disabled:cursor-not-allowed disabled:opacity-45"
              >
                Open editor
              </button>
            </div>
          );
        })}
        {!loading && pipelines.length === 0 && (
          <div className="p-8 text-center text-sm text-slate-500">
            This project has no DITTOE pipelines.
          </div>
        )}
      </div>
    </div>
  );
}
