import { resourceServerTypeInfo } from '../../../../../models/everyarrow/Resource';
import { useState } from 'react';
import { Trash2, Search, AlertCircle } from 'lucide-react';
import { PipelineMetadata } from '../../../../../models/everyarrow/PipelineMetadata';
import { Skeleton } from '../../../../skeleton';
import { Input } from '../../../../input';
import { ScrollArea } from '../../../../scroll-area';
import { Badge } from '../../../../badge';
import { Button } from '../../../../button';
import { useNavigate } from 'react-router-dom';

interface PipelineListProps {
  pipelines: PipelineMetadata[];
  selectedPipelineIds: string[];
  onRemovePipeline: (pipelineId: string) => void;
  onOpenPipeline?: (pipelineId: string) => void;
  isLoading: boolean;
}

export function PipelineList({
  pipelines,
  selectedPipelineIds,
  onRemovePipeline,
  onOpenPipeline,
  isLoading,
}: PipelineListProps) {
  const [searchTerm, setSearchTerm] = useState('');
  const navigate = useNavigate();

  // Filter pipelines based on selected IDs and search term
  const filteredPipelines = pipelines
    .filter((pipeline) => selectedPipelineIds.includes(pipeline.id))
    .filter((pipeline) =>
      pipeline.shortName.toLowerCase().includes(searchTerm.toLowerCase())
    );

  if (isLoading) {
    return (
      <div className="space-y-4">
        <Skeleton className="h-10 w-full" />
        <div className="space-y-2">
          <Skeleton className="h-14 w-full" />
          <Skeleton className="h-14 w-full" />
          <Skeleton className="h-14 w-full" />
        </div>
      </div>
    );
  }

  return (
    <div className="space-y-4">
      <div className="relative">
        <Input
          placeholder="Search pipelines..."
          value={searchTerm}
          onChange={(e) => setSearchTerm(e.target.value)}
          className="pl-10"
        />
        <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 h-4 w-4 text-slate-400" />
      </div>

      {selectedPipelineIds.length === 0 ? (
        <div className="flex flex-col items-center justify-center py-8 text-slate-500 bg-slate-50 rounded-md border border-dashed border-slate-300">
          <AlertCircle className="h-8 w-8 mb-2 text-slate-400" />
          <p>No pipelines added to this orchestration</p>
          <p className="text-sm">
            Use the &quot;Add Pipeline&quot; button to add pipelines
          </p>
        </div>
      ) : filteredPipelines.length === 0 ? (
        <div className="flex flex-col items-center justify-center py-8 text-slate-500 bg-slate-50 rounded-md border border-dashed border-slate-300">
          <AlertCircle className="h-8 w-8 mb-2 text-slate-400" />
          <p>No pipelines match your search</p>
        </div>
      ) : (
        <ScrollArea className="h-[400px] pr-4">
          <div className="space-y-2">
            {filteredPipelines.map((pipeline) => {
              const serverType = resourceServerTypeInfo(pipeline.sourceResourceToProcess?.serverType);

              return (
                <div
                  key={pipeline.id}
                  className="flex items-center justify-between p-3 bg-white rounded-md border border-slate-200 hover:border-slate-300 transition-colors"
                >
                  <div className="truncate">
                    <div className="flex items-center gap-2">
                      <p className="font-medium text-slate-900">
                        <button
                          type="button"
                          onClick={() => {
                            if (onOpenPipeline) {
                              onOpenPipeline(pipeline.id);
                              return;
                            }
                            navigate(
                              `/pipelines?pipeline_metadata_id=${pipeline.id}`
                            );
                          }}
                          className="text-left text-blue-700 hover:text-blue-800 hover:underline"
                        >
                          {pipeline.shortName}
                        </button>
                      </p>
                      <Badge variant="outline" className="text-xs bg-slate-50">
                        {serverType.name}
                      </Badge>
                    </div>
                    <p className="text-xs text-slate-500 truncate">
                      ID: {pipeline.id}
                    </p>
                  </div>
                  <Button
                    variant="ghost"
                    size="sm"
                    onClick={(event) => {
                      event.stopPropagation();
                      onRemovePipeline(pipeline.id);
                    }}
                    className="text-slate-500 hover:text-red-600 hover:bg-red-50"
                  >
                    <Trash2 className="h-4 w-4" />
                    <span className="sr-only">Remove</span>
                  </Button>
                </div>
              );
            })}
          </div>
        </ScrollArea>
      )}
    </div>
  );
}
