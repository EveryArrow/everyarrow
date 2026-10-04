'use client';

import type React from 'react';

import { useEffect, useState, useMemo } from 'react';
import * as Select from '@radix-ui/react-select';
import {
  ChevronDownIcon,
  XMarkIcon,
  MagnifyingGlassIcon,
} from '@heroicons/react/24/outline';
import type { PipelineMetadataGroup } from '../../models/everyarrow/PipelineMetadataGroup';
import { useSearchParams } from 'react-router-dom';
import { useCustomEventListener } from 'react-custom-events';
import { toast } from 'sonner';
import { useOrchestration } from '../../store/orchestrationStore';
import useOrchestrations from '../../hooks/useOrchestrations';
import { selectOrchestration } from './orchestrationSearchParams';

interface ToolbarItemProps {
  className?: string;
  text?: string;
  signal?: string | null | undefined;
}

const PipelineGroupSelectBox = ({
  className,
  text,
  signal,
}: ToolbarItemProps) => {
  const [searchParams, setSearchParams] = useSearchParams();
  const orchestrationId = searchParams.get('orchestration_id');
  const { data, isLoading, mutate } = useOrchestrations('no');
  const { selectedOrchestration, setSelectedOrchestration } = useOrchestration();

  const [searchValue, setSearchValue] = useState('');
  const [open, setOpen] = useState(false);

  // Filter and process data
  const filteredData = useMemo(() => {
    if (!data) return [];

    let filtered = data;

    // Filter out system-created groups if signal indicates
    if (signal === 'hide_system_created_orchestrations') {
      filtered = filtered.filter((_data) => !_data.is_created_by_system);
    }

    // Apply search filter
    if (searchValue) {
      const searchLower = searchValue.toLowerCase();
      filtered = filtered.filter(
        (group) => group.name && group.name.toLowerCase().includes(searchLower)
      );
    }

    return filtered;
  }, [data, signal, searchValue]);

  // Find selected group
  const selectedGroup = useMemo(() => {
    const groupFromList = data?.find((group) => group.id === orchestrationId);
    if (groupFromList) {
      return groupFromList;
    }
    if (selectedOrchestration?.id === orchestrationId) {
      return selectedOrchestration;
    }
    return undefined;
  }, [data, orchestrationId, selectedOrchestration]);

  useEffect(() => {
    if (!orchestrationId) {
      if (selectedOrchestration) {
        setSelectedOrchestration(undefined);
      }
      return;
    }

    const groupFromUrl = data?.find((group) => group.id === orchestrationId);
    if (
      groupFromUrl &&
      selectedOrchestration?.id !== groupFromUrl.id
    ) {
      setSelectedOrchestration(groupFromUrl);
    }
  }, [
    data,
    orchestrationId,
    selectedOrchestration,
    setSelectedOrchestration,
  ]);

  const handleGroupSelection = async (group_id: string) => {
    if (group_id && group_id !== 'clear') {
      setSearchParams((searchParams) =>
        selectOrchestration(searchParams, group_id)
      );

      // Find the selected orchestration from the data and update the store
      const selectedGroup = data?.find((group) => group.id === group_id);
      if (selectedGroup) {
        setSelectedOrchestration(selectedGroup);
      } else {
        // If we can't find it in the current data, try to find it by key
        try {
          const group = data?.find((g) => g.id === group_id);
          if (group) {
            setSelectedOrchestration(group as PipelineMetadataGroup);
          }
        } catch (error) {
          toast.error(`Failed to load orchestration: ${error}`);
        }
      }
    } else if (group_id === 'clear') {
      setSearchParams((searchParams) => selectOrchestration(searchParams));
      setSelectedOrchestration(undefined);
    }
  };

  const handleClear = (e: React.MouseEvent) => {
    e.stopPropagation();
    handleGroupSelection('clear');
    setSearchValue('');
  };

  useCustomEventListener(
    'mutateUsePipelineMetadataGroupsInPipelineGroupSelectBox',
    () => {
      console.log('Fetching orchestrations...');
      mutate();
    },
    []
  );

  return (
    <div className="flex flex-col items-center">
      {text && <span className="text-center text-xs mb-2">{text}</span>}

      <Select.Root
        value={orchestrationId || ''}
        onValueChange={handleGroupSelection}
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
          id="pipeline-group-select-box"
        >
          <div className="flex-1 min-w-0 mr-2">
            <span className="block truncate text-left text-black">
              {isLoading
                ? 'Loading orchestrations...'
                : selectedGroup?.name || text || 'Select orchestration...'}
            </span>
          </div>
          <div className="flex items-center gap-1 flex-shrink-0">
            {selectedGroup && (
              <div
                onPointerDown={handleClear}
                className="p-0.5 hover:bg-gray-100 rounded z-10 relative cursor-pointer"
                tabIndex={-1}
                role="button"
                aria-label="Clear selection"
              >
                <XMarkIcon className="h-4 w-4 text-gray-400" />
              </div>
            )}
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
                placeholder="Search orchestrations..."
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
                    ? 'No orchestrations found.'
                    : 'No orchestrations available.'}
                </div>
              ) : (
                filteredData.map((group) => (
                  <Select.Item
                    key={group.id}
                    value={group.id}
                    className="relative flex cursor-pointer select-none items-center rounded-sm px-2 py-1.5 text-sm outline-none hover:bg-gray-100 focus:bg-gray-100 data-[state=checked]:bg-blue-50"
                  >
                    <Select.ItemText className="truncate">
                      {group.name}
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

export default PipelineGroupSelectBox;
