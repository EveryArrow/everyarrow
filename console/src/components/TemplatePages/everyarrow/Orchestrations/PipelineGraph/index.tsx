import { useEffect, useMemo, useRef, useState } from 'react';
import { ExecutionSelect } from './ExecutionSelect';
import { useOrchestration } from '../../../../../store/orchestrationStore';
import usePipelineGroupInstrumentUnitExecutions from '../../../../../hooks/usePipelineGroupInstrumentUnitExecutions';
import usePipelineGroupExecutionDag from '../../../../../hooks/usePipelineGroupExecutionDag';
import usePipelineGroupStatusUpdates from '../../../../../hooks/usePipelineGroupStatusUpdates';
import { Card, CardContent } from '../../../../card';
import { ReactFlowProvider } from 'reactflow';
import { GraphView } from './GraphView';
import usePipelineMetadataGroupDag from '../../../../../hooks/usePipelineMetadataGroupDag';
import { toast } from 'sonner';
import { Button } from '../../../../button';
import { RefreshCw } from 'lucide-react';
import { cn } from '../../../../../utils';

export default function PipelineGraph() {
  const { selectedOrchestration } = useOrchestration();
  const [selectedExecutionId, setSelectedExecutionId] = useState<
    string | undefined
  >(undefined);
  const followLatestExecution = useRef(true);

  const { data: pipelineGroupDag, isLoading: pipelineDagGroupLoading } =
    usePipelineMetadataGroupDag(selectedOrchestration?.id);

  const {
    data: executions,
    isLoading: executionsLoading,
    mutate: refreshExecutions,
    isValidating: isRefreshingExecutions,
  } = usePipelineGroupInstrumentUnitExecutions(
    selectedOrchestration?.name,
    selectedOrchestration?.id,
    selectedExecutionId ? 4000 : 0
  );

  const { data: pipelineDagExecution, isLoading: pipelineDagExecutionLoading } =
    usePipelineGroupExecutionDag(
      selectedOrchestration?.id || undefined,
      selectedOrchestration?.name,
      selectedExecutionId || undefined,
      selectedExecutionId ? 2000 : 0
    );

  const { dag: executionUpdatedDag, executions: updatedExecutions } =
    usePipelineGroupStatusUpdates(
      pipelineDagExecution || [],
      executions || [],
      selectedExecutionId
    );

  const updatedDag = useMemo(
    () => {
      if (selectedExecutionId) {
        if (executionUpdatedDag?.length) {
          return executionUpdatedDag;
        }

        if (pipelineDagExecution?.length) {
          return pipelineDagExecution;
        }

        return [];
      }

      return (
        (executionUpdatedDag?.length ? executionUpdatedDag : pipelineGroupDag) ||
        []
      );
    },
    [executionUpdatedDag, pipelineDagExecution, pipelineGroupDag, selectedExecutionId]
  );

  const sortedExecutions = useMemo(() => {
    if (!updatedExecutions?.length) {
      return [];
    }

    const toTimestamp = (value?: string | null) => {
      if (!value) return 0;
      const parsed = new Date(value).getTime();
      return Number.isFinite(parsed) ? parsed : 0;
    };

    return [...updatedExecutions].sort((a, b) => {
      const dateA = toTimestamp(a.start_time);
      const dateB = toTimestamp(b.start_time);
      return dateB - dateA;
    });
  }, [updatedExecutions]);

  const handleExecutionChange = (executionId: string | undefined) => {
    followLatestExecution.current = false;
    setSelectedExecutionId(executionId);
  };

  const handleRefreshExecutions = () => {
    toast.info('Refreshing executions...');
    refreshExecutions();
  };

  useEffect(() => {
    followLatestExecution.current = true;
    setSelectedExecutionId(undefined);
  }, [selectedOrchestration?.id]);

  useEffect(() => {
    if (!sortedExecutions.length) {
      if (selectedExecutionId) {
        setSelectedExecutionId(undefined);
      }
      return;
    }

    const latestExecution = sortedExecutions[0];
    const selectedExecution = selectedExecutionId
      ? sortedExecutions.find((execution) => execution.id === selectedExecutionId)
      : undefined;

    if (!selectedExecution) {
      setSelectedExecutionId(latestExecution.id);
      return;
    }

    const selectedStart = new Date(selectedExecution.start_time).getTime();
    const latestStart = new Date(latestExecution.start_time).getTime();
    const latestIsRunning = !latestExecution.end_time && !latestExecution.exception;
    const latestIsNewer = latestStart > selectedStart;

    if (
      followLatestExecution.current &&
      latestExecution.id !== selectedExecution.id &&
      latestIsRunning &&
      latestIsNewer
    ) {
      setSelectedExecutionId(latestExecution.id);
    }
  }, [selectedExecutionId, sortedExecutions]);

  if (!selectedOrchestration?.id) {
    return (
      <div className="flex items-center justify-center h-[400px] text-slate-500 bg-slate-50 rounded-md border border-dashed border-slate-300">
        <div className="text-center">
          <h3 className="text-lg font-medium mb-2">
            No Orchestration Selected
          </h3>
          <p>Please select an orchestration in the Orchestration tab first.</p>
        </div>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <Card className="bg-white border-slate-200">
        <CardContent className="pt-6">
          <div className="flex items-center gap-2">
            <div className="flex-1">
              <ExecutionSelect
                executions={updatedExecutions || []}
                selectedExecutionId={selectedExecutionId}
                onSelectExecution={handleExecutionChange}
                disabled={executionsLoading}
              />
            </div>
            <div className="flex items-end h-full">
              <Button
                variant="ghost"
                size="sm"
                onClick={handleRefreshExecutions}
                disabled={executionsLoading || isRefreshingExecutions}
                className="h-8 w-8 p-0"
              >
                <RefreshCw
                  className={cn(
                    'h-4 w-4',
                    isRefreshingExecutions && 'animate-spin'
                  )}
                />
                <span className="sr-only">Refresh</span>
              </Button>
            </div>
          </div>
        </CardContent>
      </Card>

      <ReactFlowProvider>
        <GraphView
          nodes={updatedDag}
          isLoading={pipelineDagExecutionLoading || pipelineDagGroupLoading}
          selectedExecutionId={selectedExecutionId}
        />
      </ReactFlowProvider>
    </div>
  );
}
