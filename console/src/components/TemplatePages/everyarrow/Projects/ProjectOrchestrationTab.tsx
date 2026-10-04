import { resourceServerTypeInfo } from '../../../../models/everyarrow/Resource';
import { useEffect, useMemo, useState } from 'react';
import { Play, Plus, RefreshCw, Save } from 'lucide-react';
import { toast } from 'sonner';
import { Input } from '../../../input';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import { PipelineList } from '../Orchestrations/OrchestrationManager/PipelineList';
import { AddPipelineDialog } from '../Orchestrations/OrchestrationManager/AddPipelineDialog';
import type {
  ProjectOrchestration,
  ProjectPipelineRecord,
} from '../../../../projects/projectDittoeTypes';
import {
  addProjectPipelineMapping,
  removeProjectPipelineMapping,
  startProjectOrchestration,
  updateProjectOrchestration,
} from '../../../../projects/projectDittoeService';

interface ProjectOrchestrationTabProps {
  projectId: string;
  orchestration: ProjectOrchestration;
  pipelines: ProjectPipelineRecord[];
  loading: boolean;
  readOnly: boolean;
  onRefresh: () => Promise<unknown>;
  onOpenPipeline: (pipelineId: string) => void;
}

export default function ProjectOrchestrationTab({
  projectId,
  orchestration,
  pipelines,
  loading,
  readOnly,
  onRefresh,
  onOpenPipeline,
}: ProjectOrchestrationTabProps) {
  const [name, setName] = useState(orchestration.name || '');
  const [description, setDescription] = useState(
    orchestration.description || ''
  );
  const [saving, setSaving] = useState(false);
  const [addOpen, setAddOpen] = useState(false);
  const selectedPipelineIds = useMemo(
    () =>
      (orchestration.pipelineMetadataList || []).map((pipeline) => pipeline.id),
    [orchestration.pipelineMetadataList]
  );
  const metadata = pipelines.map((pipeline) => pipeline.pipeline_metadata);
  const firstSelected = metadata.find((pipeline) =>
    selectedPipelineIds.includes(pipeline.id)
  );
  const existingServerType = firstSelected?.sourceResourceToProcess.serverType;

  useEffect(() => {
    setName(orchestration.name || '');
    setDescription(orchestration.description || '');
  }, [orchestration.description, orchestration.name]);

  const save = async () => {
    setSaving(true);
    try {
      await updateProjectOrchestration(projectId, orchestration.id, {
        name,
        description,
      });
      await onRefresh();
      toast.success('Orchestration updated.');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Update failed.');
    } finally {
      setSaving(false);
    }
  };

  const start = async () => {
    setSaving(true);
    try {
      await startProjectOrchestration(projectId, orchestration.id);
      toast.success('Orchestration started.');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Start failed.');
    } finally {
      setSaving(false);
    }
  };

  const addPipeline = async (pipelineId: string) => {
    try {
      await addProjectPipelineMapping(projectId, orchestration.id, pipelineId);
      await onRefresh();
      setAddOpen(false);
      toast.success('Pipeline added to orchestration.');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Add failed.');
    }
  };

  const removePipeline = async (pipelineId: string) => {
    try {
      await removeProjectPipelineMapping(
        projectId,
        orchestration.id,
        pipelineId
      );
      await onRefresh();
      toast.success('Pipeline removed from orchestration.');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Remove failed.');
    }
  };

  return (
    <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Orchestration</div>
            <div className="text-xs text-slate-300">
              {orchestration.name || orchestration.id}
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
          onClick={() => void save()}
          disabled={readOnly || saving || !name.trim()}
        >
          <Save className="h-4 w-4" /> Save
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          onClick={() => setAddOpen(true)}
          disabled={readOnly || saving}
        >
          <Plus className="h-4 w-4" /> Add pipeline
        </WorkspaceToolbarButton>
        <WorkspaceToolbarButton
          tone="primary"
          onClick={() => void start()}
          disabled={saving || selectedPipelineIds.length === 0}
        >
          <Play className="h-4 w-4" /> Run
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>
      <div className="space-y-6 p-5">
        <div className="grid gap-4 sm:grid-cols-2">
          <label className="space-y-1.5 text-sm font-medium text-slate-700">
            Name
            <Input
              value={name}
              disabled={readOnly}
              onChange={(event) => setName(event.target.value)}
            />
          </label>
          <label className="space-y-1.5 text-sm font-medium text-slate-700">
            Description
            <Input
              value={description}
              disabled={readOnly}
              onChange={(event) => setDescription(event.target.value)}
            />
          </label>
        </div>
        <PipelineList
          pipelines={metadata}
          selectedPipelineIds={selectedPipelineIds}
          onRemovePipeline={(pipelineId) => void removePipeline(pipelineId)}
          onOpenPipeline={onOpenPipeline}
          isLoading={loading}
        />
      </div>
      <AddPipelineDialog
        open={addOpen}
        onOpenChange={setAddOpen}
        pipelines={metadata}
        selectedPipelineIds={selectedPipelineIds}
        onAddPipeline={(pipelineId) => void addPipeline(pipelineId)}
        existingServerTypeId={resourceServerTypeInfo(existingServerType).id || null}
        existingServerTypeName={resourceServerTypeInfo(existingServerType).name || null}
      />
    </div>
  );
}
