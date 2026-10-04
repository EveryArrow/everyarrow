import { useCallback, useEffect, useState } from 'react';
import { DagNode, PipelineStatus } from '../types/pipeline';
import { useSocketStore } from '../store/socketStore';
import { SocketEvents } from '../enums/SocketEvents';
import { InstrumentExecution } from '../models/everyarrow/InstrumentExecution';
import {
  normalizeExecutionStatus,
  shouldAcceptExecutionStatus,
  TERMINAL_EXECUTION_STATUSES,
} from '../utils/executionStatus';

interface PipelineStatusUpdatePayload {
  pipelineGroupExecutionId: string;
  pipelineMetadataId: string;
  pipelineExecutionId: string;
  pipelineStatus: PipelineStatus;
}

interface PipelineGroupStatusUpdatePayload {
  pipelineGroupExecutionId: string;
  pipelineGroupStatus: PipelineStatus;
}

function mergeDagState(_prevDag: DagNode[], incomingDag: DagNode[]) {
  // The refreshed DAG is persisted state and therefore authoritative. Socket
  // events only bridge the interval until the next persisted reconciliation.
  return incomingDag;
}

/**
 * Custom hook to monitor pipeline group status updates.
 * It initializes with the given DAG, subscribes to status update events,
 * and emits a MONITOR_PIPELINE_GROUP_STATUS event on mount (and off on unmount).
 */
export default function (
  initialDag: DagNode[],
  initialExecutions: InstrumentExecution[],
  groupExecutionId?: string
): { dag: DagNode[]; executions: InstrumentExecution[] } {
  const [localDag, setLocalDag] = useState<DagNode[]>(initialDag);
  const [localExecutions, setLocalExecutions] =
    useState<InstrumentExecution[]>(initialExecutions);
  const { socket, safeEmit } = useSocketStore();

  useEffect(() => {
    setLocalDag((prevDag) => mergeDagState(prevDag, initialDag));
  }, [initialDag]);

  useEffect(() => {
    setLocalExecutions(initialExecutions);
  }, [initialExecutions]);

  const handlePipelineStatusUpdate = useCallback(
    (data: string) => {
      try {
        const payload: PipelineStatusUpdatePayload = JSON.parse(data);

        if (payload.pipelineGroupExecutionId === groupExecutionId) {
          setLocalDag((prevDag) => {
            let changed = false;

            const updatedDag = prevDag.map((node) => {
              if (
                node.data.group_execution_id ===
                  payload.pipelineGroupExecutionId &&
                node.data.metadata_id === payload.pipelineMetadataId
              ) {
                if (
                  !shouldAcceptExecutionStatus(
                    node.data.status,
                    payload.pipelineStatus
                  ) &&
                  node.data.execution_id === payload.pipelineExecutionId
                ) {
                  return node;
                }

                if (
                  node.data.status === payload.pipelineStatus &&
                  node.data.execution_id === payload.pipelineExecutionId
                ) {
                  return node;
                }

                changed = true;
                return {
                  ...node,
                  data: {
                    ...node.data,
                    status: normalizeExecutionStatus(
                      payload.pipelineStatus
                    ) as PipelineStatus,
                    execution_id: payload.pipelineExecutionId,
                  },
                };
              }
              return node;
            });

            return changed ? updatedDag : prevDag;
          });
        }
      } catch (error) {
        console.error(
          `usePipelineGroupStatusUpdates: Error parsing ${SocketEvents.on_pipeline_status_update} event`,
          error
        );
      }
    },
    [groupExecutionId]
  );

  const handlePipelineGroupStatusUpdate = useCallback(
    (data: string) => {
      try {
        const payload: PipelineGroupStatusUpdatePayload = JSON.parse(data);

        if (payload.pipelineGroupExecutionId === groupExecutionId) {
          setLocalExecutions((prevExecutions) => {
            let changed = false;

            const updatedExecutions = prevExecutions.map((execution) => {
              if (execution.id === payload.pipelineGroupExecutionId) {
                const newProps: InstrumentExecution = { ...execution };

                if (
                  TERMINAL_EXECUTION_STATUSES.has(
                    normalizeExecutionStatus(payload.pipelineGroupStatus)
                  )
                ) {
                  newProps.end_time = new Date().toISOString();
                }

                if (payload.pipelineGroupStatus === 'FAILED') {
                  newProps.exception = 'Error';
                }

                changed =
                  changed ||
                  newProps.end_time !== execution.end_time ||
                  newProps.exception !== execution.exception;

                return newProps;
              }
              return execution;
            });

            return changed ? updatedExecutions : prevExecutions;
          });
        }
      } catch (error) {
        console.error(
          `usePipelineGroupStatusUpdates: Error parsing ${SocketEvents.on_pipeline_group_status_update} event`,
          error
        );
      }
    },
    [groupExecutionId]
  );

  useEffect(() => {
    if (socket && groupExecutionId) {
      const addSocketListener = () => {
        socket.on(
          SocketEvents.on_pipeline_status_update,
          handlePipelineStatusUpdate
        );

        socket.on(
          SocketEvents.on_pipeline_group_status_update,
          handlePipelineGroupStatusUpdate
        );
      };

      const removeSocketListener = () => {
        socket.off(
          SocketEvents.on_pipeline_status_update,
          handlePipelineStatusUpdate
        );

        socket.off(
          SocketEvents.on_pipeline_group_status_update,
          handlePipelineGroupStatusUpdate
        );
      };

      addSocketListener();

      return removeSocketListener;
    }
    return () => {};
  }, [
    socket,
    groupExecutionId,
    handlePipelineStatusUpdate,
    handlePipelineGroupStatusUpdate,
  ]);

  useEffect(() => {
    if (socket && groupExecutionId) {
      const payload = JSON.stringify({
        pipelineGroupExecutionId: groupExecutionId,
        toggle: true,
      });
      safeEmit(SocketEvents.monitor_pipeline_group_status, payload);
    }

    return () => {
      if (socket && groupExecutionId) {
        const payload = JSON.stringify({
          pipelineGroupExecutionId: groupExecutionId,
          toggle: false,
        });
        safeEmit(SocketEvents.monitor_pipeline_group_status, payload);
      }
    };
  }, [socket, groupExecutionId, safeEmit]);

  return { dag: localDag, executions: localExecutions };
}
