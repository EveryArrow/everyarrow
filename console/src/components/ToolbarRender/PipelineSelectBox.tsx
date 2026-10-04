import { useState, useMemo, useEffect } from 'react';
import * as Select from '@radix-ui/react-select';
import {
  ChevronDownIcon,
  MagnifyingGlassIcon,
} from '@heroicons/react/24/outline';
import usePipelineMetadataNames from '../../hooks/usePipelineMetadataNames';
import { useSearchParams } from 'react-router-dom';
import { useCustomEventListener } from 'react-custom-events';
import { toast } from 'sonner';

interface ToolbarItemProps {
  className?: string;
  text?: string;
}

const PipelineSelectBox = ({ className, text }: ToolbarItemProps) => {
  const [searchParams, setSearchParams] = useSearchParams();
  const pipelineMetadataId = searchParams.get('pipeline_metadata_id');
  const orchestrationId = searchParams.get('orchestration_id');
  const {
    data: pipelineMetadataNames,
    isLoading,
    mutate,
  } = usePipelineMetadataNames();

  const [searchValue, setSearchValue] = useState('');
  const [open, setOpen] = useState(false);

  // Filter and process data
  const filteredData = useMemo(() => {
    if (!pipelineMetadataNames) return [];

    let filtered = pipelineMetadataNames;

    // Filter by orchestration if selected
    if (orchestrationId) {
      filtered = filtered.filter((pipeline) =>
        pipeline.orchestration_ids.includes(orchestrationId)
      );
    }

    // Apply search filter
    if (searchValue) {
      const searchLower = searchValue.toLowerCase();
      filtered = filtered.filter((pipeline) =>
        pipeline.name.toLowerCase().includes(searchLower)
      );
    }

    return filtered;
  }, [pipelineMetadataNames, orchestrationId, searchValue]);

  // Find selected pipeline
  const selectedPipeline = useMemo(() => {
    return pipelineMetadataNames?.find(
      (pipeline) => pipeline.id === pipelineMetadataId
    );
  }, [pipelineMetadataNames, pipelineMetadataId]);

  const handleValueChange = (pipelineMetadataId: string) => {
    if (pipelineMetadataId && pipelineMetadataId !== 'clear') {
      setSearchParams((searchParams) => ({
        ...Object.fromEntries(searchParams),
        pipeline_metadata_id: pipelineMetadataId,
      }));
    } else if (pipelineMetadataId === 'clear') {
      setSearchParams((searchParams) => {
        const newSearchParams = new URLSearchParams(searchParams);
        newSearchParams.delete('pipeline_metadata_id');
        return newSearchParams;
      });
    }
  };

  useCustomEventListener(
    'mutateUsePipelineMetadataNamesInPipelineSelectBox',
    () => {
      toast.info('Fetching pipelines...');
      mutate();
    },
    []
  );

  // Auto-select first pipeline if none selected
  useEffect(() => {
    if (
      !pipelineMetadataId &&
      pipelineMetadataNames &&
      pipelineMetadataNames.length > 0
    ) {
      handleValueChange(pipelineMetadataNames[0].id);
    }
  }, [pipelineMetadataId, pipelineMetadataNames]);

  // Handle orchestration change
  useEffect(() => {
    if (orchestrationId && pipelineMetadataNames) {
      // Get pipelines that belong to the selected orchestration
      const orchestrationPipelines = pipelineMetadataNames.filter((pipeline) =>
        pipeline.orchestration_ids.includes(orchestrationId)
      );

      if (orchestrationPipelines.length > 0) {
        const currentPipeline = pipelineMetadataNames.find(
          (pipeline) => pipeline.id === pipelineMetadataId
        );
        // If current pipeline is not in the orchestration or no pipeline is selected, select the first one
        if (
          !currentPipeline ||
          !currentPipeline.orchestration_ids.includes(orchestrationId)
        ) {
          handleValueChange(orchestrationPipelines[0].id);
        }
      }
    }
  }, [orchestrationId, pipelineMetadataId, pipelineMetadataNames]);

  return (
    <div className="flex flex-col items-center">
      {text && <span className="text-center text-xs mb-2">{text}</span>}

      <Select.Root
        value={pipelineMetadataId || ''}
        onValueChange={handleValueChange}
        open={open}
        onOpenChange={setOpen}
        disabled={isLoading}
      >
        <Select.Trigger
          className={`
            ${className || ''} 
            w-64 min-w-[16rem] h-10 px-3 py-2
            flex items-center justify-between
            border border-gray-300 rounded-md
            bg-white text-sm
            hover:border-gray-400
            focus:outline-none focus:ring-2 focus:ring-blue-500 focus:border-blue-500
            disabled:opacity-50 disabled:cursor-not-allowed
            data-[state=open]:border-blue-500 data-[state=open]:ring-2 data-[state=open]:ring-blue-500
            ${isLoading ? 'cursor-wait' : 'cursor-pointer'}
          `}
          id="pipeline-select-box"
        >
          <div className="flex-1 min-w-0 mr-2">
            <span className="block truncate text-left text-black">
              {isLoading
                ? 'Loading pipelines...'
                : selectedPipeline?.name || text || 'Select pipeline...'}
            </span>
          </div>
          <div className="flex items-center gap-1 flex-shrink-0">
            <Select.Icon>
              <ChevronDownIcon className="h-4 w-4 text-gray-400" />
            </Select.Icon>
          </div>
        </Select.Trigger>

        <Select.Portal>
          <Select.Content
            className="overflow-hidden bg-white rounded-md border border-gray-200 shadow-lg z-50"
            position="popper"
            sideOffset={4}
            style={{
              width: 'var(--radix-select-trigger-width)',
              maxHeight: '200px',
            }}
          >
            {/* Search Input */}
            <div className="flex items-center border-b px-3 py-2">
              <MagnifyingGlassIcon className="mr-2 h-4 w-4 shrink-0 text-gray-400" />
              <input
                type="text"
                placeholder="Search pipelines..."
                value={searchValue}
                onChange={(e) => setSearchValue(e.target.value)}
                className="flex h-6 w-full bg-transparent text-sm outline-none placeholder:text-gray-400"
                onClick={(e) => e.stopPropagation()}
              />
            </div>

            <Select.Viewport className="p-1">
              {filteredData.length === 0 ? (
                <div className="py-6 text-center text-sm text-gray-500">
                  {searchValue
                    ? 'No pipelines found.'
                    : 'No pipelines available.'}
                </div>
              ) : (
                filteredData.map((pipeline) => (
                  <Select.Item
                    key={pipeline.id}
                    value={pipeline.id}
                    className="relative flex cursor-pointer select-none items-center rounded-sm px-2 py-1.5 text-sm outline-none hover:bg-gray-100 focus:bg-gray-100 data-[state=checked]:bg-blue-50"
                  >
                    <Select.ItemText className="truncate">
                      {pipeline.name}
                    </Select.ItemText>
                  </Select.Item>
                ))
              )}
            </Select.Viewport>
          </Select.Content>
        </Select.Portal>
      </Select.Root>
    </div>
  );
};

export default PipelineSelectBox;
