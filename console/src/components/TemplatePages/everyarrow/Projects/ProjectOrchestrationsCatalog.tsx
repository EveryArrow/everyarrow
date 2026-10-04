import { useState } from 'react';
import { Plus, RefreshCw } from 'lucide-react';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import GetStartedWithEveryArrowWizard from '../Orchestrations/OrchestrationManager/GetStartedWithEveryArrowWizard';
import type { ProjectOrchestration } from '../../../../projects/projectDittoeTypes';

interface ProjectOrchestrationsCatalogProps {
  projectId: string;
  orchestrations: ProjectOrchestration[];
  loading: boolean;
  readOnly: boolean;
  onRefresh: () => Promise<unknown>;
  onOpen: (orchestrationId: string) => void;
}

export default function ProjectOrchestrationsCatalog({
  projectId,
  orchestrations,
  loading,
  readOnly,
  onRefresh,
  onOpen,
}: ProjectOrchestrationsCatalogProps) {
  const [createOpen, setCreateOpen] = useState(false);

  const handleCreated = (orchestrationId: string) => {
    void onRefresh().then(() => onOpen(orchestrationId));
  };

  return (
    <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">DITTOE orchestrations</div>
            <div className="text-xs text-slate-300">
              {loading ? 'Loading...' : `${orchestrations.length} in project`}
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
        <WorkspaceToolbarButton
          tone="primary"
          onClick={() => setCreateOpen(true)}
          disabled={readOnly}
        >
          <Plus className="h-4 w-4" /> Create orchestration
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>
      <div className="grid gap-3 p-4 sm:grid-cols-2 xl:grid-cols-3">
        {orchestrations.map((orchestration) => (
          <button
            key={orchestration.id}
            type="button"
            onClick={() => onOpen(orchestration.id)}
            className="rounded-lg border border-slate-200 p-4 text-left transition hover:border-orange-300 hover:bg-orange-50"
          >
            <div className="font-semibold text-slate-900">
              {orchestration.name || orchestration.id}
            </div>
            <div className="mt-1 line-clamp-2 text-sm text-slate-600">
              {orchestration.description || 'No description'}
            </div>
            <div className="mt-3 text-xs text-slate-500">
              {orchestration.pipelineMetadataList?.length || 0} pipeline(s)
            </div>
          </button>
        ))}
        {!loading && orchestrations.length === 0 && (
          <div className="col-span-full p-8 text-center text-sm text-slate-500">
            This project has no DITTOE orchestrations.
          </div>
        )}
      </div>
      <GetStartedWithEveryArrowWizard
        isOpen={createOpen}
        onClose={() => setCreateOpen(false)}
        title="Create project orchestration"
        projectId={projectId}
        onCreated={handleCreated}
      />
    </div>
  );
}
