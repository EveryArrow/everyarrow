import { useEffect, useMemo } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Activity, Clock3, ListTree } from 'lucide-react';
import { useOrchestration } from '../../../../store/orchestrationStore';
import usePipelineGroupInstrumentUnitExecutions from '../../../../hooks/usePipelineGroupInstrumentUnitExecutions';
import usePipelineGroupExecutionDag from '../../../../hooks/usePipelineGroupExecutionDag';
import { ExecutionSelect } from '../Orchestrations/PipelineGraph/ExecutionSelect';
import PipelineLogs from '../Orchestrations/PipelineLogs';
import { Card, CardContent, CardHeader, CardTitle } from '../../../card';
import { cn } from '../../../../utils';
import { formatDuration } from '../../../../lib/utils';
import type { DagNode, PipelineStatus } from '../../../../types/pipeline';
import { comparePipelineRuns } from './runOrdering';

function getStatusTone(status?: PipelineStatus) {
  switch (status) {
    case 'SUCCESSFUL':
      return 'border-green-200 bg-green-50 text-green-800';
    case 'COMPLETED_WITH_ERRORS':
      return 'border-yellow-200 bg-yellow-50 text-yellow-800';
    case 'FAILED':
      return 'border-red-200 bg-red-50 text-red-800';
    case 'IN_PROGRESS':
      return 'border-blue-200 bg-blue-50 text-blue-800';
    case 'QUEUED':
    case 'WAITING':
      return 'border-orange-200 bg-orange-50 text-orange-800';
    default:
      return 'border-slate-200 bg-slate-50 text-slate-700';
  }
}

function normalizeDuration(value: unknown): number {
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : 0;
}

export default function RunsWorkspace() {
  const [searchParams, setSearchParams] = useSearchParams();
  const { selectedOrchestration } = useOrchestration();

  const selectedGroupExecutionId = searchParams.get('group_execution_id') || undefined;
  const selectedMetadataId = searchParams.get('metadata_id') || '';
  const selectedPipelineExecutionId = searchParams.get('execution_id') || '';

  const {
    data: orchestrationExecutions,
    isLoading: executionsLoading,
  } = usePipelineGroupInstrumentUnitExecutions(
    selectedOrchestration?.name,
    selectedOrchestration?.id,
    selectedGroupExecutionId ? 4000 : 0
  );

  const sortedExecutions = useMemo(() => {
    const safeExecutions = Array.isArray(orchestrationExecutions)
      ? [...orchestrationExecutions]
      : [];

    return safeExecutions.sort((a, b) => {
      const aTime = a?.start_time ? new Date(a.start_time).getTime() : 0;
      const bTime = b?.start_time ? new Date(b.start_time).getTime() : 0;
      return bTime - aTime;
    });
  }, [orchestrationExecutions]);

  const activeGroupExecutionId = selectedGroupExecutionId || sortedExecutions[0]?.id;

  const { data: executionDag, isLoading: dagLoading } = usePipelineGroupExecutionDag(
    selectedOrchestration?.id,
    selectedOrchestration?.name,
    activeGroupExecutionId,
    activeGroupExecutionId ? 4000 : 0
  );

  const pipelineRuns = useMemo(() => {
    const safeNodes = Array.isArray(executionDag) ? executionDag : [];
    return [...safeNodes].sort(comparePipelineRuns);
  }, [executionDag]);

  useEffect(() => {
    if (!selectedOrchestration?.id || !sortedExecutions.length) {
      return;
    }

    if (selectedGroupExecutionId) {
      return;
    }

    const nextParams = new URLSearchParams(searchParams);
    nextParams.set('orchestration_id', selectedOrchestration.id);
    nextParams.set('group_execution_id', sortedExecutions[0].id);
    setSearchParams(nextParams, { replace: true });
  }, [
    searchParams,
    selectedGroupExecutionId,
    selectedOrchestration?.id,
    setSearchParams,
    sortedExecutions,
  ]);

  useEffect(() => {
    if (!selectedOrchestration?.id) {
      return;
    }

    const nextParams = new URLSearchParams(searchParams);
    let changed = false;

    if (searchParams.get('orchestration_id') !== selectedOrchestration.id) {
      nextParams.set('orchestration_id', selectedOrchestration.id);
      changed = true;
    }

    if (activeGroupExecutionId && searchParams.get('group_execution_id') !== activeGroupExecutionId) {
      nextParams.set('group_execution_id', activeGroupExecutionId);
      changed = true;
    }

    if (!pipelineRuns.length) {
      if (changed) {
        setSearchParams(nextParams, { replace: true });
      }
      return;
    }

    const selectedPipeline = pipelineRuns.find(
      (node) =>
        node.data.metadata_id === selectedMetadataId &&
        (node.data.execution_id || '') === selectedPipelineExecutionId
    );

    const fallbackPipeline =
      pipelineRuns.find((node) => node.data.execution_id) || pipelineRuns[0];

    if (!selectedPipeline && fallbackPipeline) {
      nextParams.set('metadata_id', fallbackPipeline.data.metadata_id || fallbackPipeline.id);
      if (fallbackPipeline.data.execution_id) {
        nextParams.set('execution_id', fallbackPipeline.data.execution_id);
      } else {
        nextParams.delete('execution_id');
      }
      nextParams.set('status', fallbackPipeline.data.status || 'PENDING');
      nextParams.set(
        'initial_duration',
        normalizeDuration(fallbackPipeline.data.duration).toString()
      );
      changed = true;
    }

    if (changed) {
      setSearchParams(nextParams, { replace: true });
    }
  }, [
    activeGroupExecutionId,
    pipelineRuns,
    searchParams,
    selectedMetadataId,
    selectedOrchestration?.id,
    selectedPipelineExecutionId,
    setSearchParams,
  ]);

  const handleExecutionChange = (nextExecutionId: string | undefined) => {
    const nextParams = new URLSearchParams(searchParams);

    if (nextExecutionId) {
      nextParams.set('group_execution_id', nextExecutionId);
    } else {
      nextParams.delete('group_execution_id');
    }

    nextParams.delete('metadata_id');
    nextParams.delete('execution_id');
    nextParams.delete('status');
    nextParams.delete('initial_duration');
    setSearchParams(nextParams);
  };

  const handlePipelineSelect = (node: DagNode) => {
    const nextParams = new URLSearchParams(searchParams);
    nextParams.set('group_execution_id', activeGroupExecutionId || '');
    nextParams.set('metadata_id', node.data.metadata_id || node.id);

    if (node.data.execution_id) {
      nextParams.set('execution_id', node.data.execution_id);
    } else {
      nextParams.delete('execution_id');
    }

    nextParams.set('status', node.data.status || 'PENDING');
    nextParams.set(
      'initial_duration',
      normalizeDuration(node.data.duration).toString()
    );
    setSearchParams(nextParams);
  };

  if (!selectedOrchestration?.id) {
    return (
      <div className="flex items-center justify-center h-[400px] text-slate-500 bg-slate-50 rounded-md border border-dashed border-slate-300 mt-6">
        <div className="text-center">
          <h3 className="text-lg font-medium mb-2">No orchestration selected</h3>
          <p>Select an orchestration first, then we can browse runs by pipeline.</p>
        </div>
      </div>
    );
  }

  return (
    <div className="flex h-[calc(100dvh-180px)] min-h-0 flex-col gap-4 overflow-hidden pt-4">
      <Card className="bg-white border-slate-200">
        <CardHeader className="pb-3">
          <CardTitle className="text-lg font-medium flex items-center gap-2">
            <Activity className="h-5 w-5 text-slate-700" />
            Run Browser
          </CardTitle>
        </CardHeader>
        <CardContent className="pt-0">
          <ExecutionSelect
            executions={sortedExecutions}
            selectedExecutionId={activeGroupExecutionId}
            onSelectExecution={handleExecutionChange}
            disabled={executionsLoading}
          />
        </CardContent>
      </Card>

      <div className="grid min-h-0 flex-1 gap-6 grid-cols-[minmax(180px,30%)_minmax(0,1fr)]">
        <Card className="bg-white border-slate-200 min-h-0 flex flex-col overflow-hidden">
          <CardHeader className="pb-3">
            <CardTitle className="text-lg font-medium flex items-center gap-2">
              <ListTree className="h-5 w-5 text-slate-700" />
              Pipelines In Run
            </CardTitle>
          </CardHeader>
          <CardContent className="pt-0 min-h-0 flex-1 overflow-y-auto overscroll-contain">
            <div className="space-y-3">
              {pipelineRuns.length === 0 ? (
                <div className="rounded-lg border border-dashed border-slate-300 bg-slate-50 p-4 text-sm text-slate-500">
                  {dagLoading
                    ? 'Loading pipeline executions...'
                    : 'No pipeline executions found for this run yet.'}
                </div>
              ) : (
                pipelineRuns.map((node) => {
                  const isSelected =
                    node.data.metadata_id === selectedMetadataId &&
                    (node.data.execution_id || '') === selectedPipelineExecutionId;

                  return (
                    <button
                      key={`${node.data.metadata_id || node.id}-${node.data.execution_id || 'pending'}`}
                      type="button"
                      onClick={() => handlePipelineSelect(node)}
                      className={cn(
                        'w-full rounded-lg border p-3 text-left transition-colors',
                        isSelected
                          ? 'border-orange-400 bg-orange-50 shadow-sm'
                          : 'border-slate-200 bg-white hover:border-slate-300 hover:bg-slate-50'
                      )}
                    >
                      <div>
                        <div className="line-clamp-3 break-words font-medium leading-5 text-slate-900">
                          {node.data.label}
                        </div>
                        <div className="mt-3 flex items-center justify-between gap-3">
                          <div className="flex items-center gap-2 text-xs text-slate-500">
                            <Clock3 className="h-3.5 w-3.5" />
                            <span>{formatDuration(normalizeDuration(node.data.duration))}</span>
                          </div>
                          <span
                            className={cn(
                              'shrink-0 rounded-full border px-2 py-0.5 text-[11px] font-medium',
                              getStatusTone(node.data.status)
                            )}
                          >
                            {(node.data.status || 'PENDING').replace(/_/g, ' ')}
                          </span>
                        </div>
                        {node.data.provider && (
                          <div className="mt-2 break-all text-xs text-slate-500">
                            Provider: <span className="font-medium text-slate-700">{node.data.provider}</span>
                            {node.data.instance_id && (
                              <> · Runtime: {node.data.instance_id}</>
                            )}
                          </div>
                        )}
                      </div>
                    </button>
                  );
                })
              )}
            </div>
          </CardContent>
        </Card>

        <div className="min-h-0 overflow-y-auto overscroll-contain" key={selectedPipelineExecutionId}>
          {selectedMetadataId && selectedPipelineExecutionId ? (
            <PipelineLogs />
          ) : (
            <Card className="bg-white border-slate-200">
              <CardContent className="py-12 text-center text-slate-500">
                Pick a pipeline from the left to view its execution summary and logs.
              </CardContent>
            </Card>
          )}
        </div>
      </div>
    </div>
  );
}
