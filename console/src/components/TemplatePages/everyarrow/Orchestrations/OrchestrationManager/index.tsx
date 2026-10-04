import { resourceServerTypeInfo } from '../../../../../models/everyarrow/Resource';
import { useState, useEffect, useMemo, useCallback } from 'react';
import { PipelineMetadataDependency } from '../../../../../models/everyarrow/PipelineMetadataDependency';
import usePipelineMetadatas from '../../../../../hooks/usePipelineMetadatas';
import usePipelineMetadataGroup from '../../../../../hooks/usePipelineMetadataGroup';
import { useOrchestration } from '../../../../../store/orchestrationStore';
import { toast } from 'sonner';
import { Card, CardContent, CardHeader, CardTitle } from '../../../../card';
import { Database, GitBranch, Plus, RefreshCw } from 'lucide-react';
import { Button } from '../../../../button';
import { PipelineList } from './PipelineList';
import { AddPipelineDialog } from './AddPipelineDialog';
import { DependencyConfigDialog } from './DependencyConfigDialog';
import { sendEvent } from '../../../../../hooks/useBackend';

export default function OrchestrationManager() {
  /* ------------------------------------------------------------------
   * Global state ----------------------------------------------------- */
  const { setSelectedOrchestration, selectedOrchestration } =
    useOrchestration();

  /* ------------------------------------------------------------------
   * Local state ------------------------------------------------------ */
  const [isAddPipelineOpen, setIsAddPipelineOpen] = useState(false);
  const [isDependencyDialogOpen, setIsDependencyDialogOpen] = useState(false);
  const [selectedPipelines, setSelectedPipelines] = useState<string[]>([]);
  const [dependencies, setDependencies] = useState<
    PipelineMetadataDependency[]
  >([]);

  /* ------------------------------------------------------------------
   * Data fetching ---------------------------------------------------- */
  const { data: allPipelines, isLoading: pipelinesLoading } =
    usePipelineMetadatas('basic');

  // fetch the full metadata for the currently selected orchestration, including dependencies
  const {
    data: selectedGroup,
    isLoading: groupLoading,
    mutate: mutatePipelineMetadataGroup,
  } = usePipelineMetadataGroup(selectedOrchestration?.id, 'names_only');

  /* ------------------------------------------------------------------
   * Derived data ----------------------------------------------------- */
  const existingServerType = useMemo(() => {
    if (!selectedPipelines.length || !allPipelines)
      return { id: null, name: null };
    const firstPipeline = allPipelines.find((p) =>
      selectedPipelines.includes(p.pipeline_metadata.id)
    );

    return resourceServerTypeInfo(firstPipeline?.pipeline_metadata.sourceResourceToProcess.serverType);
  }, [selectedPipelines, allPipelines]);

  const isLoading = pipelinesLoading || groupLoading;

  const selectedPipelineObjects = useMemo(
    () =>
      allPipelines?.filter((p) =>
        selectedPipelines.includes(p.pipeline_metadata.id)
      ) || [],
    [allPipelines, selectedPipelines]
  );

  /* ------------------------------------------------------------------
   * Effects ---------------------------------------------------------- */
  // When the orchestration changes, sync selected pipelines & dependencies
  useEffect(() => {
    // If URL has orchestration_id but selectedOrchestration is not set, don't clear selections
    const urlParams = new URLSearchParams(window.location.search);
    const orchestrationIdFromUrl = urlParams.get('orchestration_id');

    if (
      (!selectedOrchestration?.id && !orchestrationIdFromUrl) ||
      !allPipelines
    ) {
      setSelectedPipelines([]);
      setDependencies([]);
      return;
    }

    // Sync pipelines -----------------------------------------------------------
    const pipelinesInGroup = allPipelines
      .filter((p) =>
        selectedGroup?.pipelineMetadataList?.some(
          (m) => m.id === p.pipeline_metadata.id
        )
      )
      .map((p) => p.pipeline_metadata.id);
    setSelectedPipelines(pipelinesInGroup);

    // Sync dependencies --------------------------------------------------------
    setDependencies(selectedGroup?.dependencies || []);
  }, [
    selectedOrchestration?.id,
    allPipelines,
    selectedGroup,
    setSelectedOrchestration,
  ]);

  /* ------------------------------------------------------------------
   * Handlers --------------------------------------------------------- */
  const handleAddPipeline = useCallback(
    async (pipelineId: string) => {
      if (!allPipelines) return;
      const pipelineToAdd = allPipelines.find(
        (p) => p.pipeline_metadata.id === pipelineId
      );
      if (!pipelineToAdd) {
        toast.error('Pipeline not found');
        return;
      }

      const serverType =
        resourceServerTypeInfo(pipelineToAdd.pipeline_metadata.sourceResourceToProcess.serverType);
      if (existingServerType.id && serverType.id !== existingServerType.id) {
        toast.error(
          `This pipeline has a different source server type (${serverType.name}) than the existing pipelines in this orchestration (${existingServerType.name}).`
        );
        return;
      }

      setIsAddPipelineOpen(false);

      await sendEvent(null, {
        type: 'add_pipeline_metadata_mapping',
        params: { group_id: selectedOrchestration?.id, id: pipelineId },
      })
        .then(() => {
          mutatePipelineMetadataGroup();
          toast.success('Pipeline added successfully');
          toast.info('Refreshing orchestration...');
        })
        .catch((err) => {
          toast.error(`Failed to add pipeline: ${err}`);
        });
    },
    [allPipelines, existingServerType.id, existingServerType.name]
  );

  const handleRemovePipeline = useCallback(
    (pipelineId: string) => {
      sendEvent(null, {
        type: 'delete_pipeline_metadata_mapping',
        params: { group_id: selectedOrchestration?.id, id: pipelineId },
      })
        .then(() => {
          toast.success('Pipeline removed successfully');
          mutatePipelineMetadataGroup();
          toast.info('Refreshing orchestration...');
        })
        .catch((err) => {
          toast.error(`Failed to remove pipeline: ${err}`);
        });
    },
    [selectedOrchestration?.id, mutatePipelineMetadataGroup]
  );

  /* ------------------------------------------------------------------
   * Render ----------------------------------------------------------- */
  return (
    <div className="container mx-auto space-y-6">
      {/* -------------------- Orchestration Details ------------------- */}
      {selectedOrchestration?.id && selectedOrchestration && (
        <Card className="bg-white border-slate-200">
          <CardHeader className="pb-3">
            <CardTitle className="text-lg font-medium flex items-center">
              <Database className="h-5 w-5 mr-2 text-slate-700" /> Orchestration
              Information
            </CardTitle>
          </CardHeader>

          <CardContent className="pt-0">
            <div className="grid grid-cols-2 gap-4">
              <div>
                <p className="text-sm font-medium text-slate-500">
                  Orchestration Name
                </p>
                <p className="text-base font-semibold text-slate-900">
                  {selectedOrchestration.name}
                </p>
              </div>
              <div>
                <p className="text-sm font-medium text-slate-500">
                  Number of Pipelines
                </p>
                <p className="text-base font-semibold text-slate-900">
                  {isLoading ? (
                    <RefreshCw className="h-4 w-4 animate-spin" />
                  ) : (
                    selectedPipelines.length
                  )}
                </p>
              </div>
              {existingServerType.name && (
                <div>
                  <p className="text-sm font-medium text-slate-500">
                    Source Server Type
                  </p>
                  <p className="text-base font-semibold text-slate-900">
                    {existingServerType.name}
                  </p>
                </div>
              )}
              {selectedOrchestration.description && (
                <div className="col-span-2">
                  <p className="text-sm font-medium text-slate-500">
                    Description
                  </p>
                  <p className="text-base text-slate-900">
                    {selectedOrchestration.description}
                  </p>
                </div>
              )}
            </div>
          </CardContent>
        </Card>
      )}

      {/* -------------------- Pipeline Controls ---------------------- */}
      {selectedOrchestration?.id && (
        <>
          <div className="flex justify-between items-center">
            <h2 className="text-xl font-semibold text-slate-900">Pipelines</h2>
            <div className="flex gap-2">
              <Button
                onClick={() => setIsAddPipelineOpen(true)}
                className="gap-2 bg-orange-500 hover:bg-orange-600 text-white"
                disabled={isLoading}
              >
                <Plus className="h-4 w-4" /> Add Pipeline
              </Button>
              <Button
                onClick={() => setIsDependencyDialogOpen(true)}
                className="gap-2 bg-orange-500 hover:bg-orange-600 text-white"
                disabled={isLoading || selectedPipelines.length < 2}
              >
                <GitBranch className="h-4 w-4" /> Configure Dependencies
              </Button>
            </div>
          </div>

          <Card className="bg-white border-slate-200 shadow-sm">
            <CardHeader className="pb-3">
              <CardTitle className="text-lg font-medium text-slate-900">
                Pipelines in Orchestration
              </CardTitle>
            </CardHeader>
            <CardContent>
              <PipelineList
                pipelines={allPipelines?.map((p) => p.pipeline_metadata) || []}
                selectedPipelineIds={selectedPipelines}
                onRemovePipeline={handleRemovePipeline}
                isLoading={isLoading}
              />
            </CardContent>
          </Card>
        </>
      )}

      {/* -------------------- Dialogs -------------------------------- */}
      <AddPipelineDialog
        open={isAddPipelineOpen}
        onOpenChange={setIsAddPipelineOpen}
        pipelines={allPipelines?.map((p) => p.pipeline_metadata) || []}
        selectedPipelineIds={selectedPipelines}
        onAddPipeline={handleAddPipeline}
        existingServerTypeId={existingServerType.id}
        existingServerTypeName={existingServerType.name}
      />

      {selectedOrchestration?.id && (
        <DependencyConfigDialog
          open={isDependencyDialogOpen}
          onOpenChange={setIsDependencyDialogOpen}
          orchestrationId={selectedOrchestration?.id}
          pipelines={selectedPipelineObjects.map((p) => p.pipeline_metadata)}
          dependencies={dependencies}
        />
      )}
    </div>
  );
}
