import { resourceServerTypeInfo } from '../../../../../models/everyarrow/Resource';
import { useState, useMemo } from 'react';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogFooter,
} from '../../../../dialog';
import { Button } from '../../../../button';
import { Input } from '../../../../input';
import { ScrollArea } from '../../../../scroll-area';
import { Search, Plus, Database } from 'lucide-react';
import { Alert, AlertDescription } from '../../../../alert';
import { Badge } from '../../../../badge';
import { PipelineMetadata } from '../../../../../models/everyarrow/PipelineMetadata';

interface AddPipelineDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  pipelines: PipelineMetadata[];
  selectedPipelineIds: string[];
  onAddPipeline: (pipelineId: string) => void;
  existingServerTypeId: number | null;
  existingServerTypeName: string | null;
}

export function AddPipelineDialog({
  open,
  onOpenChange,
  pipelines,
  selectedPipelineIds,
  onAddPipeline,
  existingServerTypeId,
  existingServerTypeName,
}: AddPipelineDialogProps) {
  const [searchTerm, setSearchTerm] = useState('');

  // Filter pipelines that are not already selected and match search term
  // Also filter by server type if there's an existing server type
  const availablePipelines = useMemo(() => {
    // First, filter out already selected pipelines
    const notSelectedPipelines = pipelines.filter(
      (pipeline) => !selectedPipelineIds.includes(pipeline.id)
    );

    // Then, apply server type filtering if needed
    const serverTypeFilteredPipelines = notSelectedPipelines.filter(
      (pipeline) => {
        // If we have existing pipelines with a server type, filter by that server type
        if (existingServerTypeId !== null && selectedPipelineIds.length > 0) {
          const sourceResource = pipeline.sourceResourceToProcess;
          if (!sourceResource || !sourceResource.serverType) return false;

          const serverType = sourceResource.serverType;

          // Handle both string and object formats for serverType
          if (typeof serverType === 'string') {
            // If we have a string, we can't compare by ID, so we'll skip this pipeline
            return false;
          } else if (typeof serverType === 'object' && serverType) {
            // Explicitly check if the IDs match
            return serverType.id === existingServerTypeId;
          }
          return false;
        }

        // If no existing server type or no pipelines selected yet, show all
        return true;
      }
    );

    // Finally, apply search term filtering
    return serverTypeFilteredPipelines.filter(
      (pipeline) =>
        pipeline.shortName.toLowerCase().includes(searchTerm.toLowerCase()) ||
        pipeline.id.toLowerCase().includes(searchTerm.toLowerCase())
    );
  }, [pipelines, selectedPipelineIds, searchTerm, existingServerTypeId]);

  // Check if we're filtering by server type
  const isFilteringByServerType =
    existingServerTypeId !== null && selectedPipelineIds.length > 0;

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-lg max-w-[95vw] w-full">
        <DialogHeader>
          <DialogTitle>Add Pipeline</DialogTitle>
        </DialogHeader>
        {isFilteringByServerType && (
          <Alert variant="info" className="bg-blue-50 border-blue-200">
            <Database className="h-4 w-4 text-blue-600" />
            <AlertDescription>
              Only showing pipelines with source server type:{' '}
              <strong>{existingServerTypeName}</strong>
            </AlertDescription>
          </Alert>
        )}
        <div className="space-y-4 py-4">
          <div className="relative">
            <Input
              placeholder="Search pipelines..."
              value={searchTerm}
              onChange={(e) => setSearchTerm(e.target.value)}
              className="pl-10"
              autoFocus
            />
            <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 h-4 w-4 text-slate-400" />
          </div>

          <ScrollArea className="h-[300px] pr-4">
            <div className="space-y-2">
              {availablePipelines.length === 0 ? (
                <div className="flex flex-col items-center justify-center py-8 text-slate-500">
                  <p>No matching pipelines found</p>
                </div>
              ) : (
                availablePipelines.map((pipeline) => {
                  const { name: serverTypeName } =
                    resourceServerTypeInfo(pipeline.sourceResourceToProcess.serverType);

                  return (
                    <div
                      key={pipeline.id}
                      className="flex items-start gap-3 p-3 bg-white rounded-md border border-slate-200 hover:border-slate-300 transition-colors"
                    >
                      <div className="flex-1 min-w-0">
                        <p className="font-medium text-slate-900 break-words leading-tight">
                          {pipeline.shortName}
                        </p>
                        <div className="flex items-center gap-2 mt-1">
                          <Badge variant="outline" className="text-xs">
                            Source: {serverTypeName}
                          </Badge>
                        </div>
                      </div>
                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={() => {
                          onAddPipeline(pipeline.id);
                        }}
                        className="text-slate-500 hover:text-green-600 hover:bg-green-50"
                      >
                        <Plus className="h-4 w-4" />
                        <span className="sr-only">Add</span>
                      </Button>
                    </div>
                  );
                })
              )}
            </div>
          </ScrollArea>
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            Close
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
