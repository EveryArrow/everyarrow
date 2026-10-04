import { useState } from 'react';
import { Search, ZoomIn, ZoomOut, Maximize2 } from 'lucide-react';
import {
  Tooltip,
  TooltipContent,
  TooltipProvider,
  TooltipTrigger,
} from '../../../../tooltip';
import { Badge } from '../../../../badge';
import { Separator } from '../../../../separator';
import { Input } from '../../../../input';
import { Button } from '../../../../button';
import type { CanonicalExecutionStatus } from '../../../../../utils/executionStatus';

interface FocusControlsProps {
  nodeCount: number;
  edgeCount: number;
  onSearch: (term: string) => void;
  onFocusNode: (nodeId: string | null) => void;
  onZoomIn: () => void;
  onZoomOut: () => void;
  onFitView: () => void;
  focusedNodeId: string | null;
  statusCounts: Partial<Record<CanonicalExecutionStatus, number>>;
}

export function FocusControls({
  nodeCount,
  edgeCount,
  onSearch,
  onFocusNode,
  onZoomIn,
  onZoomOut,
  onFitView,
  focusedNodeId,
  statusCounts,
}: FocusControlsProps) {
  const [searchTerm, setSearchTerm] = useState('');

  const handleSearch = () => {
    onSearch(searchTerm);
  };

  const handleClearFocus = () => {
    onFocusNode(null);
  };

  return (
    <TooltipProvider>
      <div className="flex flex-col gap-2 p-2 bg-white rounded-md shadow-md">
        <div className="flex items-center justify-between mb-1">
          <div className="text-sm font-medium text-slate-700">
            Graph Controls
          </div>
          <div className="flex items-center gap-1">
            <Badge variant="outline" className="text-xs bg-slate-100">
              {nodeCount} nodes
            </Badge>
            <Badge variant="outline" className="text-xs bg-slate-100">
              {edgeCount} edges
            </Badge>
          </div>
        </div>

        <Separator className="my-1" />

        {Object.keys(statusCounts).length > 0 && (
          <div
            className="flex max-w-64 flex-wrap gap-1 text-xs text-slate-600"
            aria-label="Execution state counts"
          >
            {Object.entries(statusCounts).map(([state, count]) => (
              <span key={state} className="rounded bg-slate-100 px-2 py-1">
                <strong>{count}</strong>{' '}
                {state.toLowerCase().replace(/_/g, ' ')}
              </span>
            ))}
          </div>
        )}

        <div className="relative">
          <Input
            placeholder="Search nodes..."
            value={searchTerm}
            onChange={(e) => setSearchTerm(e.target.value)}
            className="pr-8 text-sm"
            onKeyDown={(e) => e.key === 'Enter' && handleSearch()}
          />
          <Button
            size="icon"
            variant="ghost"
            className="absolute right-0 top-0 h-full w-8 p-0"
            onClick={handleSearch}
          >
            <Search className="h-4 w-4" />
          </Button>
        </div>

        {focusedNodeId && (
          <div className="flex items-center justify-between">
            <div className="text-xs text-slate-600">Focused on node</div>
            <Button
              variant="outline"
              size="sm"
              onClick={handleClearFocus}
              className="h-7 text-xs"
            >
              Clear focus
            </Button>
          </div>
        )}

        <div className="flex items-center justify-between">
          <div className="flex items-center gap-1">
            <Tooltip>
              <TooltipTrigger asChild>
                <Button
                  variant="outline"
                  size="icon"
                  className="h-8 w-8"
                  onClick={onZoomIn}
                >
                  <ZoomIn className="h-4 w-4" />
                </Button>
              </TooltipTrigger>
              <TooltipContent>Zoom In</TooltipContent>
            </Tooltip>

            <Tooltip>
              <TooltipTrigger asChild>
                <Button
                  variant="outline"
                  size="icon"
                  className="h-8 w-8"
                  onClick={onZoomOut}
                >
                  <ZoomOut className="h-4 w-4" />
                </Button>
              </TooltipTrigger>
              <TooltipContent>Zoom Out</TooltipContent>
            </Tooltip>

            <Tooltip>
              <TooltipTrigger asChild>
                <Button
                  variant="outline"
                  size="icon"
                  className="h-8 w-8"
                  onClick={onFitView}
                >
                  <Maximize2 className="h-4 w-4" />
                </Button>
              </TooltipTrigger>
              <TooltipContent>Fit View</TooltipContent>
            </Tooltip>
          </div>
        </div>
      </div>
    </TooltipProvider>
  );
}
