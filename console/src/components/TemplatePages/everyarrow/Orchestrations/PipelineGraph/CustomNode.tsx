import { memo, useEffect, useState } from 'react';
import { Handle, Position, type NodeProps } from 'reactflow';
import {
  Clock,
  AlertCircle,
  CheckCircle,
  PlayCircle,
  Focus,
  AlertTriangle,
} from 'lucide-react';
import { PipelineStatus } from '../../../../../types/pipeline';
import { cn } from '../../../../../utils';
import { formatDuration } from '../../../../../lib/utils';
import { Link, useSearchParams } from 'react-router-dom';

function getStatusColor(status?: PipelineStatus): string {
  switch (status) {
    case 'PENDING':
      return 'bg-white border-slate-400 text-slate-900';
    case 'SUCCESSFUL':
      return 'bg-white border-green-500 text-slate-900';
    case 'COMPLETED_WITH_ERRORS':
      return 'bg-white border-yellow-500 text-slate-900';
    case 'FAILED':
    case 'TIMED_OUT':
    case 'CANCELLED':
      return 'bg-white border-red-500 text-slate-900';
    case 'IN_PROGRESS':
    case 'RUNNING':
    case 'HEARTBEAT':
      return 'bg-blue-50 border-blue-600 text-slate-900 shadow-blue-200';
    case 'QUEUED':
    case 'WAITING':
    case 'PROVISIONING':
      return 'bg-white border-orange-500 text-slate-900';
    default:
      return 'bg-white border-slate-300 text-slate-900';
  }
}

function getStatusIcon(status?: PipelineStatus) {
  switch (status) {
    case 'PENDING':
      return <Clock className="h-4 w-4 text-slate-500" />;
    case 'SUCCESSFUL':
      return <CheckCircle className="h-4 w-4 text-green-600" />;
    case 'COMPLETED_WITH_ERRORS':
      return <AlertTriangle className="h-4 w-4 text-yellow-600" />;
    case 'FAILED':
    case 'TIMED_OUT':
    case 'CANCELLED':
      return <AlertCircle className="h-4 w-4 text-red-600" />;
    case 'IN_PROGRESS':
    case 'RUNNING':
    case 'HEARTBEAT':
      return <PlayCircle className="h-4 w-4 text-blue-600 animate-pulse" />;
    case 'QUEUED':
    case 'WAITING':
    case 'PROVISIONING':
      return <Clock className="h-4 w-4 text-orange-600" />;
    default:
      return <Clock className="h-4 w-4 text-slate-400" />;
  }
}

export const CustomNode = memo(
  ({ data }: NodeProps) => {
    const {
      label,
      status,
      inExecutionView,
      isFocused,
      isHighlighted,
      onFocus,
      metadata_id,
      execution_id,
      group_execution_id,
      failure_code,
      failure_message,
    } = data;

    /* --------------------------------------------------------------
     * Preserve orchestration_id from the current URL ------------- */

    const [localDuration, setLocalDuration] = useState<number>(
      Math.max(0, data.duration || 0)
    );

    useEffect(() => {
      setLocalDuration(Math.max(0, data.duration || 0));
    }, [data.duration]);

    useEffect(() => {
      if (['IN_PROGRESS', 'RUNNING', 'HEARTBEAT'].includes(data.status)) {
        const interval = setInterval(() => {
          setLocalDuration((prev) => prev + 1000);
        }, 1000);
        return () => clearInterval(interval);
      }
      return () => null;
    }, [data.status]);

    const [searchParams] = useSearchParams();
    const orchestrationId = searchParams.get('orchestration_id') ?? '';

    const statusColorClass = getStatusColor(status);
    const statusIcon = getStatusIcon(status);
    const isRunning = ['IN_PROGRESS', 'RUNNING', 'HEARTBEAT'].includes(status);
    const hasActiveFailure =
      Boolean(failure_message) &&
      Boolean(status) &&
      ['FAILED', 'TIMED_OUT', 'CANCELLED', 'COMPLETED_WITH_ERRORS'].includes(
        status as PipelineStatus
      );

    // Build log URL, keeping orchestration_id and adding required params
    const logUrl =
      metadata_id && execution_id && group_execution_id
        ? (() => {
            const params = new URLSearchParams();
            params.set('workspace_tab', 'runs');
            if (orchestrationId)
              params.set('orchestration_id', orchestrationId);
            params.set('metadata_id', metadata_id);
            params.set('execution_id', execution_id);
            params.set('group_execution_id', group_execution_id);
            params.set('status', status || '');
            params.set(
              'initial_duration',
              Math.max(0, localDuration ?? 0).toString()
            );
            return `/pipelines?${params.toString()}`;
          })()
        : null;

    return (
      <div
        className={cn(
          'px-4 py-3 rounded-lg shadow-md border-2 w-[200px] cursor-pointer transition-all duration-200 hover:shadow-lg relative',
          !inExecutionView
            ? 'bg-white border-slate-300 text-slate-900'
            : statusColorClass,
          isRunning && 'border-[3px] ring-2 ring-blue-200 animate-pulse-border',
          isFocused && 'ring-2 ring-orange-500 ring-offset-2',
          !isHighlighted && 'opacity-40'
        )}
        onClick={onFocus}
        title={label}
      >
        <Handle
          type="target"
          position={Position.Left}
          className={cn(
            '!w-3 !h-3',
            isHighlighted ? '!bg-slate-400' : '!bg-slate-300'
          )}
          isConnectable={false}
        />

        <div className="font-medium text-sm mb-1 text-slate-900 truncate">
          {label}
        </div>

        {inExecutionView && (
          <div className="flex items-center justify-between text-xs">
            <div className="flex items-center gap-1">
              {statusIcon}
              <span className="text-slate-700">
                {status?.replace(/_/g, ' ').toUpperCase()}
              </span>
            </div>

            <div className="flex items-center gap-1 text-slate-600">
              <Clock className="h-3 w-3" />
              <span>{formatDuration(localDuration)}</span>
            </div>
          </div>
        )}

        {logUrl && inExecutionView && (
          <div className="mt-2 text-xs">
            <Link
              to={logUrl}
              className="text-blue-600 hover:text-blue-800 hover:underline"
              onClick={(e) => e.stopPropagation()}
            >
              View Logs
            </Link>
          </div>
        )}

        {hasActiveFailure && (
          <div
            className="mt-2 border-t border-red-200 pt-2 text-xs text-red-700 line-clamp-2"
            title={failure_message}
          >
            {failure_code ? `${failure_code}: ` : ''}
            {failure_message}
          </div>
        )}

        {isFocused && (
          <div className="absolute -top-2 -right-2 bg-orange-500 text-white rounded-full p-1">
            <Focus className="h-3 w-3" />
          </div>
        )}

        <Handle
          type="source"
          position={Position.Right}
          className={cn(
            '!w-3 !h-3',
            isHighlighted ? '!bg-slate-400' : '!bg-slate-300'
          )}
          isConnectable={false}
        />
      </div>
    );
  },
  (prevProps, nextProps) => {
    const prevData = prevProps.data;
    const nextData = nextProps.data;

    return (
      prevData.label === nextData.label &&
      prevData.status === nextData.status &&
      prevData.duration === nextData.duration &&
      prevData.inExecutionView === nextData.inExecutionView &&
      prevData.isFocused === nextData.isFocused &&
      prevData.isHighlighted === nextData.isHighlighted
      && prevData.failure_code === nextData.failure_code
      && prevData.failure_message === nextData.failure_message
    );
  }
);

CustomNode.displayName = 'CustomNode';
