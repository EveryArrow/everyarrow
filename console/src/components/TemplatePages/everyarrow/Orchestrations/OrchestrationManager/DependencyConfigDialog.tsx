import { resourceServerTypeInfo } from '../../../../../models/everyarrow/Resource';
import { useState, useEffect } from 'react';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
} from '../../../../dialog';
import { Button } from '../../../../button';
import { ScrollArea } from '../../../../scroll-area';
import { Checkbox } from '../../../../checkbox';
import { Label } from '../../../../label';
import { Plus, X } from 'lucide-react';
import { Badge } from '../../../../badge';
import {
  Command,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
} from '../../../../command';
import { Popover, PopoverContent, PopoverTrigger } from '../../../../popover';
import { PipelineMetadata } from '../../../../../models/everyarrow/PipelineMetadata';
import { PipelineMetadataDependency } from '../../../../../models/everyarrow/PipelineMetadataDependency';
import { toast } from 'sonner';
import { wouldCreateCycle } from '../../../../../utils/dag-adapters';
import { sendEvent } from '../../../../../hooks/useBackend';

// Types for component props
interface DependencyBadgeProps {
  dependency: PipelineMetadataDependency;
  dependentPipeline: PipelineMetadata | undefined;
  pipelineId: string;
  onRemove: (pipelineId: string, dependsOnId: string) => void;
  onRunOnErrorsChange: (
    pipelineId: string,
    dependsOnId: string,
    checked: boolean
  ) => void;
}

interface AddDependencyPopoverProps {
  pipelineId: string;
  availableDependencies: PipelineMetadata[];
  isOpen: boolean;
  onOpenChange: (open: boolean) => void;
  onAddDependency: (pipelineId: string, dependsOnId: string) => void;
}

interface DependencyRowProps {
  pipeline: PipelineMetadata;
  dependencies: PipelineMetadataDependency[];
  availableDependencies: PipelineMetadata[];
  allPipelines: PipelineMetadata[];
  isPopoverOpen: boolean;
  onPopoverOpenChange: (open: boolean) => void;
  onAddDependency: (pipelineId: string, dependsOnId: string) => void;
  onRemoveDependency: (pipelineId: string, dependsOnId: string) => void;
  onRunOnErrorsChange: (
    pipelineId: string,
    dependsOnId: string,
    checked: boolean
  ) => void;
}

interface DependencyConfigDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  orchestrationId: string;
  pipelines: PipelineMetadata[];
  dependencies: PipelineMetadataDependency[];
}

// Component for individual dependency badges
function DependencyBadge({
  dependency,
  dependentPipeline,
  pipelineId,
  onRemove,
  onRunOnErrorsChange,
}: DependencyBadgeProps) {
  return (
    <div className="flex items-center gap-2">
      <Badge
        variant="secondary"
        className="flex items-center gap-1 py-1 px-2 bg-blue-100 text-blue-800 hover:bg-blue-200"
      >
        {dependentPipeline?.shortName ||
          dependency.dependentPipelineMetadataId.substring(0, 8)}
        <Button
          variant="ghost"
          size="sm"
          className="h-4 w-4 p-0 text-blue-600 hover:text-red-500"
          onClick={() =>
            onRemove(pipelineId, dependency.dependentPipelineMetadataId)
          }
        >
          <X className="h-3 w-3" />
          <span className="sr-only">Remove dependency</span>
        </Button>
      </Badge>
      <div className="flex items-center space-x-1">
        <Checkbox
          id={`run-on-errors-${pipelineId}-${dependency.dependentPipelineMetadataId}`}
          checked={dependency.runOnErrors}
          onCheckedChange={(checked) =>
            onRunOnErrorsChange(
              pipelineId,
              dependency.dependentPipelineMetadataId,
              checked === true
            )
          }
        />
        <Label
          htmlFor={`run-on-errors-${pipelineId}-${dependency.dependentPipelineMetadataId}`}
          className="text-xs text-slate-600"
        >
          Run on errors
        </Label>
      </div>
    </div>
  );
}

// Component for adding dependencies with search
function AddDependencyPopover({
  pipelineId,
  availableDependencies,
  isOpen,
  onOpenChange,
  onAddDependency,
}: AddDependencyPopoverProps) {
  return (
    <Popover open={isOpen} onOpenChange={onOpenChange}>
      <PopoverTrigger asChild>
        <Button
          variant="outline"
          size="sm"
          className="h-8 px-2 text-xs hover:bg-slate-50"
          disabled={availableDependencies.length === 0}
        >
          <Plus className="h-3 w-3 mr-1" />
          Add Dependency
        </Button>
      </PopoverTrigger>
      <PopoverContent className="w-80 p-0" align="start">
        <Command>
          <CommandInput placeholder="Search pipelines..." className="h-9" />
          <CommandList>
            <CommandEmpty>No available pipelines found.</CommandEmpty>
            <CommandGroup>
              <ScrollArea className="h-[200px]">
                {availableDependencies.map((availablePipeline) => {
                  const serverTypeName =
                    resourceServerTypeInfo(availablePipeline.sourceResourceToProcess.serverType).name;
                  return (
                    <CommandItem
                      key={availablePipeline.id}
                      value={availablePipeline.shortName}
                      onSelect={() =>
                        onAddDependency(pipelineId, availablePipeline.id)
                      }
                      className="cursor-pointer"
                    >
                      <div className="flex flex-col">
                        <span className="font-medium">
                          {availablePipeline.shortName}
                        </span>
                        <span className="text-xs text-slate-500">
                          Source: {serverTypeName}
                        </span>
                      </div>
                    </CommandItem>
                  );
                })}
              </ScrollArea>
            </CommandGroup>
          </CommandList>
        </Command>
      </PopoverContent>
    </Popover>
  );
}

// Component for each pipeline row in the data grid
function DependencyRow({
  pipeline,
  dependencies,
  availableDependencies,
  allPipelines,
  isPopoverOpen,
  onPopoverOpenChange,
  onAddDependency,
  onRemoveDependency,
  onRunOnErrorsChange,
}: DependencyRowProps) {
  return (
    <div className="grid grid-cols-2 gap-4 py-3 border-b border-slate-100">
      {/* Pipeline Column */}
      <div className="flex flex-col">
        <div className="font-medium text-sm">{pipeline.shortName}</div>
        <div className="text-xs text-slate-500">
          {resourceServerTypeInfo(pipeline.sourceResourceToProcess.serverType).name}
        </div>
      </div>

      {/* Dependencies Column */}
      <div className="flex flex-col space-y-2">
        {/* Existing Dependencies */}
        {dependencies.length > 0 && (
          <div className="space-y-2">
            {dependencies.map((dep) => {
              const dependentPipeline = allPipelines.find(
                (p) => p.id === dep.dependentPipelineMetadataId
              );
              return (
                <DependencyBadge
                  key={dep.dependentPipelineMetadataId}
                  dependency={dep}
                  dependentPipeline={dependentPipeline}
                  pipelineId={pipeline.id}
                  onRemove={onRemoveDependency}
                  onRunOnErrorsChange={onRunOnErrorsChange}
                />
              );
            })}
          </div>
        )}

        {/* Add Dependency Button */}
        <div className="flex">
          <AddDependencyPopover
            pipelineId={pipeline.id}
            availableDependencies={availableDependencies}
            isOpen={isPopoverOpen}
            onOpenChange={onPopoverOpenChange}
            onAddDependency={onAddDependency}
          />
        </div>

        {/* No dependencies message */}
        {dependencies.length === 0 && (
          <div className="text-xs text-slate-400 italic">No dependencies</div>
        )}
      </div>
    </div>
  );
}

export function DependencyConfigDialog({
  open,
  onOpenChange,
  orchestrationId,
  pipelines,
  dependencies,
}: DependencyConfigDialogProps) {
  const [localDependencies, setLocalDependencies] = useState<
    PipelineMetadataDependency[]
  >([]);
  const [openPopovers, setOpenPopovers] = useState<Record<string, boolean>>({});

  // Initialize local dependencies when the dialog opens or dependencies change
  useEffect(() => {
    setLocalDependencies([...dependencies]);
  }, [dependencies]);

  // Reset popovers when dialog opens
  useEffect(() => {
    if (open) {
      setOpenPopovers({});
    }
  }, [open]);

  const updateDependencies = async (
    pipelineId: string,
    newDependencies: PipelineMetadataDependency[]
  ) => {
    try {
      const pipelineDeps = newDependencies.filter(
        (dep) => dep.pipelineMetadataId === pipelineId
      );

      await sendEvent(null, {
        type: 'update_pipeline_metadata_dependencies',
        params: {
          group_id: orchestrationId,
          depends_on_ids: pipelineDeps.map((dep) => dep.dependentPipelineMetadataId),
          run_on_errors: pipelineDeps.map((dep) => dep.runOnErrors),
          id: pipelineId,
        },
      });

      toast.success('Dependencies updated successfully');
    } catch (err) {
      toast.error(`Failed to update dependencies: ${err}`);
    }
  };

  const handleAddDependency = async (
    pipelineId: string,
    dependsOnId: string
  ) => {
    if (wouldCreateCycle([...localDependencies], dependsOnId, pipelineId)) {
      toast.error(
        'Cannot add this dependency as it would create a circular dependency.'
      );
      return;
    }

    const newDependency = new PipelineMetadataDependency(
      orchestrationId,
      pipelineId,
      dependsOnId,
      false
    );

    const updatedDependencies = [...localDependencies, newDependency];
    setLocalDependencies(updatedDependencies);
    setOpenPopovers((prev) => ({ ...prev, [pipelineId]: false }));
    await updateDependencies(pipelineId, updatedDependencies);
  };

  const handleRemoveDependency = async (
    pipelineId: string,
    dependsOnId: string
  ) => {
    const updatedDependencies = localDependencies.filter(
      (dep) =>
        !(
          dep.pipelineMetadataId === pipelineId &&
          dep.dependentPipelineMetadataId === dependsOnId
        )
    );
    setLocalDependencies(updatedDependencies);
    await updateDependencies(pipelineId, updatedDependencies);
  };

  const handleRunOnErrorsChange = async (
    pipelineId: string,
    dependsOnId: string,
    checked: boolean
  ) => {
    const updatedDependencies = localDependencies.map((dep) => {
      if (
        dep.pipelineMetadataId === pipelineId &&
        dep.dependentPipelineMetadataId === dependsOnId
      ) {
        return { ...dep, runOnErrors: checked };
      }
      return dep;
    });
    setLocalDependencies(updatedDependencies);
    await updateDependencies(pipelineId, updatedDependencies);
  };

  const getPipelineDependencies = (pipelineId: string) => {
    return localDependencies.filter(
      (dep) => dep.pipelineMetadataId === pipelineId
    );
  };

  const getAvailableDependencies = (pipelineId: string) => {
    const currentDependencies = getPipelineDependencies(pipelineId);
    const currentDependencyIds = currentDependencies.map(
      (dep) => dep.dependentPipelineMetadataId
    );

    return pipelines.filter((pipeline) => {
      if (pipeline.id === pipelineId) return false;
      if (currentDependencyIds.includes(pipeline.id)) return false;
      return !wouldCreateCycle(localDependencies, pipeline.id, pipelineId);
    });
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-4xl max-h-[80vh]">
        <DialogHeader>
          <DialogTitle>Configure Pipeline Dependencies</DialogTitle>
        </DialogHeader>

        <div className="py-4">
          <ScrollArea className="h-[60vh]">
            <div className="space-y-4">
              <div className="grid grid-cols-2 gap-4 pb-2 border-b">
                <div className="font-semibold text-sm text-slate-700">
                  Pipeline
                </div>
                <div className="font-semibold text-sm text-slate-700">
                  Depends On
                </div>
              </div>

              {pipelines.map((pipeline) => {
                const pipelineDependencies = getPipelineDependencies(
                  pipeline.id
                );
                const availableDeps = getAvailableDependencies(pipeline.id);
                const isPopoverOpen = openPopovers[pipeline.id] || false;

                return (
                  <DependencyRow
                    key={pipeline.id}
                    pipeline={pipeline}
                    dependencies={pipelineDependencies}
                    availableDependencies={availableDeps}
                    allPipelines={pipelines}
                    isPopoverOpen={isPopoverOpen}
                    onPopoverOpenChange={(open) =>
                      setOpenPopovers((prev) => ({
                        ...prev,
                        [pipeline.id]: open,
                      }))
                    }
                    onAddDependency={handleAddDependency}
                    onRemoveDependency={handleRemoveDependency}
                    onRunOnErrorsChange={handleRunOnErrorsChange}
                  />
                );
              })}
            </div>
          </ScrollArea>
        </div>
      </DialogContent>
    </Dialog>
  );
}
