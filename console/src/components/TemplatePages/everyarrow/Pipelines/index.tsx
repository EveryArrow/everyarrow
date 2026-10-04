import { PipelineEditor } from './pipeline-editor/pipeline-editor';
import { emitCustomEvent, useCustomEventListener } from 'react-custom-events';
import { usePipelineStore } from './pipeline-editor/store';
import { toast } from 'sonner';
import { sendEvent } from '../../../../hooks/useBackend';
import { PipelineAddWizard } from './pipeline-add-wizard/pipeline-add-wizard';
import { useEffect, useState } from 'react';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../../../components/dialog';
import { Button } from '../../../../components/button';
import { useSearchParams } from 'react-router-dom';
import usePipelineMetadata from '../../../../hooks/usePipelineMetadata';
import { getDefaultPerchEnvironment, initializeBehaviors } from '../utils';
import SetupOrchestrationProgress from '../../../SetupOrchestrationProgress';
import { Play, Save, Trash2 } from 'lucide-react';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import { useActiveProjectId } from '../../../../projects/useActiveProjectId';
import { resolveDittoeProjectId } from '../../../../dittoe/projectContext';

interface PipelinesProps {
  projectId?: string | undefined;
  pipelineId?: string;
  embedded?: boolean;
}

export default function Pipelines({
  projectId,
  pipelineId,
  embedded = false,
}: PipelinesProps = {}) {
  const activeProjectId = useActiveProjectId();
  const resolvedProjectId = resolveDittoeProjectId(projectId, activeProjectId);
  const setIsNew = usePipelineStore((state) => state.setIsNew);
  const isNew = usePipelineStore((state) => state.isNew);
  const setMetadata = usePipelineStore((state) => state.setMetadata);
  const [isDeleteDialogOpen, setIsDeleteDialogOpen] = useState(false);
  const [setupRequestId, setSetupRequestId] = useState<string | null>(null);
  const [isSetupDialogOpen, setIsSetupDialogOpen] = useState(false);
  const pipelineMetadata = usePipelineStore((state) => state.metadata);
  const [searchParams, setSearchParams] = useSearchParams();
  const pipelineMetadataId =
    pipelineId ?? searchParams.get('pipeline_metadata_id');

  const { data: fetchedPipelineMetadata, isLoading } = usePipelineMetadata(
    pipelineMetadataId,
    projectId
  );

  useEffect(() => {
    if (fetchedPipelineMetadata && fetchedPipelineMetadata.pipeline_metadata) {
      initializeBehaviors(fetchedPipelineMetadata.pipeline_metadata);
      setMetadata(fetchedPipelineMetadata.pipeline_metadata);
    }
  }, [fetchedPipelineMetadata, setMetadata]);

  // Event listeners
  useCustomEventListener('onPipelineNewButtonClick', () => {
    setIsNew(true);
  });

  useCustomEventListener('onPipelineStartButtonClick', async () => {
    if (!pipelineMetadata.id) {
      toast.error('No pipeline selected');
      return;
    }

    toast.info('Starting pipeline...');

    await sendEvent(null, {
      type: 'create_orchestration',
      params: {
        ...(projectId ? { project_id: projectId } : {}),
        name:
          pipelineMetadata.shortName + ' ' + new Date().toLocaleString('en-US'),
        pipeline_metadata_ids: [pipelineMetadata.id],
        perch_environment: await getDefaultPerchEnvironment(),
      },
    })
      .then(async ({ requestId }) => {
        emitCustomEvent(
          'mutateUsePipelineMetadataGroupsInPipelineGroupSelectBox'
        );
        setSetupRequestId(requestId);
        setIsSetupDialogOpen(true);
      })
      .catch((error) => {
        toast.error(
          'Failed to create orchestration: ' +
            (error instanceof Error ? error.message : 'An error occurred')
        );
      });
  });

  useCustomEventListener('onPipelineSaveButtonClick', () => {
    if (!pipelineMetadata.id) {
      toast.error('No pipeline selected');
      return;
    }

    sendEvent(null, {
      type: 'update_pipeline_metadata',
      params: {
        ...(projectId ? { project_id: projectId } : {}),
        id: pipelineMetadata.id,
        pipeline_metadata: pipelineMetadata,
        source_server_id: pipelineMetadata.sourceResourceToProcess.server.id,
        target_server_id: pipelineMetadata.targetResourceToProcess.server.id,
      },
    }).catch((error) => {
      toast.error(
        'Failed to save pipeline: ' +
          (error instanceof Error ? error.message : 'An error occurred')
      );
    });
  });

  useCustomEventListener('onPipelineDeleteButtonClick', () => {
    if (!pipelineMetadata.id) {
      toast.error('No pipeline selected');
      return;
    }

    setIsDeleteDialogOpen(true);
  });

  const handleSetupComplete = (
    success: boolean,
    message: string,
    pipelineMetadataGroupId?: string
  ) => {
    setIsSetupDialogOpen(false);
    setSetupRequestId(null);
    if (success && pipelineMetadataGroupId) {
      sendEvent(null, {
        type: 'start_pipeline_metadata_group',
        params: {
          ...(projectId ? { project_id: projectId } : {}),
          pipelineMetadataGroupId,
        },
      })
        .then(() => toast.success('Pipeline started successfully'))
        .catch((error) =>
          toast.error(
            'Failed to start pipeline: ' +
              (error instanceof Error ? error.message : 'An error occurred')
          )
        );
    } else {
      toast.error('Orchestration setup failed: ' + message);
    }
  };

  const handleDeletePipeline = () => {
    setIsDeleteDialogOpen(false);
    toast.info('Deleting pipeline...');

    sendEvent(null, {
      type: 'delete_pipeline_metadata',
      params: {
        ...(projectId ? { project_id: projectId } : {}),
        id: pipelineMetadata.id,
      },
    })
      .then(() => {
        toast.success('Pipeline deleted successfully');
        emitCustomEvent('mutateUsePipelineMetadataNamesInPipelineSelectBox');
        setSearchParams((searchParams) => {
          const newSearchParams = new URLSearchParams(searchParams);
          newSearchParams.delete('pipeline_metadata_id');
          return newSearchParams;
        });
      })
      .catch((error) => {
        toast.error(
          'Failed to delete pipeline: ' +
            (error instanceof Error ? error.message : 'An error occurred')
        );
      });
  };

  if (isLoading) {
    return (
      <div className="flex items-center justify-center min-h-screen">
        <div className="animate-spin rounded-full h-12 w-12 border-t-2 border-b-2 border-primary"></div>
      </div>
    );
  }

  return (
    <>
      {embedded && (
        <WorkspaceToolbar
          primary={
            <div className="text-white">
              <div className="text-sm font-semibold">Pipeline editor</div>
              <div className="text-xs text-slate-300">
                {pipelineMetadata.shortName || pipelineMetadataId}
              </div>
            </div>
          }
        >
          <WorkspaceToolbarButton
            onClick={() => emitCustomEvent('onPipelineSaveButtonClick')}
            disabled={!pipelineMetadata.id}
          >
            <Save className="h-4 w-4" /> Save
          </WorkspaceToolbarButton>
          <WorkspaceToolbarButton
            tone="primary"
            onClick={() => emitCustomEvent('onPipelineStartButtonClick')}
            disabled={!pipelineMetadata.id}
          >
            <Play className="h-4 w-4" /> Run
          </WorkspaceToolbarButton>
          <WorkspaceToolbarButton
            tone="danger"
            onClick={() => emitCustomEvent('onPipelineDeleteButtonClick')}
            disabled={!pipelineMetadata.id}
          >
            <Trash2 className="h-4 w-4" /> Delete
          </WorkspaceToolbarButton>
        </WorkspaceToolbar>
      )}
      <PipelineAddWizard
        isOpen={isNew}
        onClose={() => setIsNew(false)}
        projectId={resolvedProjectId ?? undefined}
      />
      <PipelineEditor />

      <Dialog open={isSetupDialogOpen} onOpenChange={setIsSetupDialogOpen}>
        <DialogContent
          className="bg-white max-w-lg"
          aria-describedby="setup-progress-desc"
        >
          <DialogHeader>
            <DialogTitle>Setting Up Orchestration</DialogTitle>
            <DialogDescription id="setup-progress-desc">
              Please wait while your pipeline orchestration is being set up.
            </DialogDescription>
          </DialogHeader>
          <SetupOrchestrationProgress
            requestId={setupRequestId}
            onComplete={handleSetupComplete}
          />
        </DialogContent>
      </Dialog>

      <Dialog open={isDeleteDialogOpen} onOpenChange={setIsDeleteDialogOpen}>
        <DialogContent
          className="bg-white"
          aria-describedby="delete-pipeline-desc"
        >
          <DialogHeader>
            <DialogTitle>Confirm Deletion</DialogTitle>
            <DialogDescription id="delete-pipeline-desc">
              Are you sure you want to delete the pipeline &quot;
              {pipelineMetadata.shortName}&quot;? This action cannot be undone.
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button
              variant="outline"
              onClick={() => setIsDeleteDialogOpen(false)}
            >
              Cancel
            </Button>
            <Button variant="destructive" onClick={handleDeletePipeline}>
              Delete
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
