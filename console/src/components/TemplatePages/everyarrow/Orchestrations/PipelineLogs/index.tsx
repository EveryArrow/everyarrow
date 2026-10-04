// src/components/TemplatePages/everyarrow/PipelineLogs/index.tsx

import { useEffect, useMemo, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import useSWR from 'swr';
import { LogCard } from './LogCard';
import { LogViewer } from './LogViewer';
import { ExecutionSummary } from './ExecutionSummary';
import { PipelineStatus } from '../../../../../types/pipeline';
import { useSocketStore } from '../../../../../store/socketStore';
import { useSocketEvents } from '../../../../../hooks/useSocketEvents';
import { SocketEvents } from '../../../../../enums/SocketEvents';
import useInstrumentExecutions, {
  ExecutionSummaryProvenance,
  InstrumentExecutionStatistics,
} from '../../../../../hooks/useInstrumentExecutions';
import { sendQuery } from '../../../../../hooks/useBackend';
import { Card, CardContent } from '../../../../card';
import usePipelineGroupInstrumentUnitExecutions from '../../../../../hooks/usePipelineGroupInstrumentUnitExecutions';
import usePipelineGroupExecutionDag from '../../../../../hooks/usePipelineGroupExecutionDag';
import { useOrchestration } from '../../../../../store/orchestrationStore';
import { NO_LOGS_FOUND_STRING } from './executionSummaryParser';
import {
  normalizeExecutionStatus,
  shouldAcceptExecutionStatus,
} from '../../../../../utils/executionStatus';

interface LogPayload {
  pipelineMetadataId: string;
  pipelineExecutionId: string;
  logs: string[];
}

interface StatusUpdatePayload {
  pipelineGroupExecutionId: string;
  pipelineMetadataId: string;
  pipelineExecutionId: string;
  pipelineStatus: PipelineStatus;
}

interface ErrorCountUpdatePayload {
  pipelineMetadataId: string;
  pipelineExecutionId: string;
  errorCount: number;
}

interface ArtifactExecutionSummary {
  available: boolean;
  pending?: boolean;
  message?: string;
  statistics?: Partial<InstrumentExecutionStatistics> & {
    processingTimeMs?: number;
  };
  provenance?: ExecutionSummaryProvenance;
}

const getLogsFromSocketPayload = (
  data: string,
  eventName: SocketEvents
): LogPayload | null => {
  const payload = JSON.parse(data) as Partial<LogPayload> & { error?: string };

  if (payload.error) {
    console.error(`${eventName} returned an error`, payload.error);
    return null;
  }

  if (!Array.isArray(payload.logs)) {
    console.error(`${eventName} payload did not contain a logs array`, payload);
    return null;
  }

  return {
    pipelineMetadataId: payload.pipelineMetadataId ?? '',
    pipelineExecutionId: payload.pipelineExecutionId ?? '',
    logs: payload.logs,
  };
};

/**
 * PipelineLogs Component
 *
 * Displays the pipeline logs along with a header panel showing pipeline details,
 * live status, and total duration. The back button navigates smoothly to the
 * previous page without a full reload, preserving the state.
 */
export default function PipelineLogs() {
  const [searchParams, setSearchParams] = useSearchParams();
  const orchestrationId = searchParams.get('orchestration_id') || '';
  const pipelineGroupExecutionId = searchParams.get('group_execution_id');
  const pipelineMetadataId = searchParams.get('metadata_id') || '';
  const pipelineExecutionId = searchParams.get('execution_id') || '';
  const requestedPipelineMetadataId =
    searchParams.get('pipeline_metadata_id') || '';
  const { selectedOrchestration } = useOrchestration();

  const { data: groupExecutions } = usePipelineGroupInstrumentUnitExecutions(
    selectedOrchestration?.name,
    orchestrationId || selectedOrchestration?.id
  );
  const defaultGroupExecutionId = useMemo(() => {
    if (pipelineGroupExecutionId || !groupExecutions?.length) return undefined;
    return [...groupExecutions].sort(
      (a, b) =>
        new Date(b.start_time).getTime() - new Date(a.start_time).getTime()
    )[0]?.id;
  }, [groupExecutions, pipelineGroupExecutionId]);
  const effectiveGroupExecutionId =
    pipelineGroupExecutionId || defaultGroupExecutionId;
  const { data: executionDag } = usePipelineGroupExecutionDag(
    orchestrationId || selectedOrchestration?.id,
    selectedOrchestration?.name,
    effectiveGroupExecutionId
  );

  useEffect(() => {
    if (!effectiveGroupExecutionId || !executionDag?.length) return;

    const selectedNode = executionDag.find(
      (node) => node.data.execution_id === pipelineExecutionId
    );
    if (selectedNode && pipelineGroupExecutionId) return;

    const requestedNode = executionDag.find(
      (node) =>
        node.data.metadata_id === requestedPipelineMetadataId &&
        node.data.execution_id
    );
    const defaultNode =
      requestedNode ?? executionDag.find((node) => node.data.execution_id);
    if (!defaultNode?.data.execution_id) return;

    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current);
        next.set('group_execution_id', effectiveGroupExecutionId);
        next.set('metadata_id', defaultNode.data.metadata_id || defaultNode.id);
        next.set('execution_id', defaultNode.data.execution_id as string);
        next.set('status', defaultNode.data.status || 'PENDING');
        next.set('initial_duration', String(defaultNode.data.duration || 0));
        return next;
      },
      { replace: true }
    );
  }, [
    effectiveGroupExecutionId,
    executionDag,
    pipelineExecutionId,
    pipelineGroupExecutionId,
    requestedPipelineMetadataId,
    setSearchParams,
  ]);

  // Retrieve initial status and duration from search parameters.
  const initialStatusParam = searchParams.get('status');
  const initialDurationParam = searchParams.get('initial_duration');

  // Local state for logs, status, duration (in seconds), and error count
  const [logs, setLogs] = useState<string[]>([]);
  const [status, setStatus] = useState<PipelineStatus>(
    normalizeExecutionStatus(initialStatusParam || 'RUNNING') as PipelineStatus
  );
  const [duration, setDuration] = useState<number>(
    initialDurationParam ? parseInt(initialDurationParam, 10) : 0
  );
  const [, setErrorCount] = useState<number>(0);

  useEffect(() => {
    const persistedNode = executionDag?.find(
      (node) => node.data.execution_id === pipelineExecutionId
    );
    if (!persistedNode) return;

    setStatus(
      normalizeExecutionStatus(persistedNode.data.status) as PipelineStatus
    );
    if (typeof persistedNode.data.duration === 'number') {
      setDuration(persistedNode.data.duration);
    }
  }, [executionDag, pipelineExecutionId]);

  const terminalRef = useRef<HTMLDivElement>(null);
  const { safeEmit } = useSocketStore();

  // The execution DAG already owns the selected pipeline's display identity.
  const pipelineShortName = executionDag?.find(node =>
    node.data.execution_id === pipelineExecutionId && node.data.metadata_id === pipelineMetadataId)?.data.label;
  const pipelineName = pipelineShortName || pipelineMetadataId;

  useEffect(() => {
    let cancelled = false;

    const loadHistoricalLogs = async () => {
      if (
        !pipelineMetadataId ||
        !pipelineExecutionId ||
        !effectiveGroupExecutionId ||
        !orchestrationId ||
        !pipelineShortName
      ) {
        return;
      }

      try {
        const response = await sendQuery(
          null,
          {
            type: 'get_pipeline_logs',
            params: {
              orchestration_id: orchestrationId,
              group_execution_id: effectiveGroupExecutionId,
              pipeline_id: pipelineMetadataId,
              pipeline_execution_id: pipelineExecutionId,
              pipeline_name: pipelineShortName,
              tail_bytes: 65536,
            },
          },
          15000
        );

        if (cancelled) return;

        if (response?.content) {
          const historicalLogs = response.content
            .split(/\r?\n/)
            .filter((line: string) => line.length > 0);
          setLogs((prevLogs) => {
            if (prevLogs.length > 0) return prevLogs;
            return historicalLogs.length > 0
              ? historicalLogs
              : [NO_LOGS_FOUND_STRING];
          });
        }
      } catch (error) {
        console.error('Unable to load historical pipeline logs', error);
      }
    };

    loadHistoricalLogs();

    return () => {
      cancelled = true;
    };
  }, [
    orchestrationId,
    effectiveGroupExecutionId,
    pipelineMetadataId,
    pipelineExecutionId,
    pipelineShortName,
  ]);

  // Listen for log updates via socket events.
  useSocketEvents(SocketEvents.monitor_pipeline_logs, (data: string) => {
    try {
      const payload = getLogsFromSocketPayload(
        data,
        SocketEvents.monitor_pipeline_logs
      );
      if (!payload) return;

      if (payload.pipelineExecutionId !== pipelineExecutionId) return;

      // Check for "Total Error Count:" log line and extract error count
      payload.logs.forEach((log) => {
        const errorCountMatch = log.match(/^Total Error Count: (\d+)$/);
        if (errorCountMatch) {
          const count = parseInt(errorCountMatch[1], 10);
          setErrorCount(count);
          console.log('Extracted error count from initial logs:', count);
        }
      });

      setLogs([...payload.logs]);
    } catch (e) {
      console.error(
        `Error parsing ${SocketEvents.monitor_pipeline_logs} event`,
        e
      );
    }
  });

  // Append new logs when received.
  useSocketEvents(SocketEvents.on_logs_received, (data: string) => {
    try {
      const payload = getLogsFromSocketPayload(
        data,
        SocketEvents.on_logs_received
      );
      if (!payload) return;

      if (payload.pipelineExecutionId === pipelineExecutionId) {
        // Check for "Total Error Count:" log line and extract error count
        payload.logs.forEach((log) => {
          const errorCountMatch = log.match(/^Total Error Count: (\d+)$/);
          if (errorCountMatch) {
            const count = parseInt(errorCountMatch[1], 10);
            setErrorCount(count);
            console.log('Extracted error count from log:', count);
          }
        });

        setLogs((prevLogs) => {
          if (prevLogs.length === 1 && prevLogs[0] === NO_LOGS_FOUND_STRING)
            return [...payload.logs];
          return [...prevLogs, ...payload.logs];
        });
      }
    } catch (e) {
      console.error(`Error parsing ${SocketEvents.on_logs_received} event`, e);
    }
  });

  // Update the pipeline status based on socket events.
  useSocketEvents(SocketEvents.on_pipeline_status_update, (data: string) => {
    try {
      const payload: StatusUpdatePayload = JSON.parse(data);
      if (payload.pipelineExecutionId === pipelineExecutionId) {
        const nextStatus = normalizeExecutionStatus(
          payload.pipelineStatus
        ) as PipelineStatus;
        setStatus((currentStatus) =>
          shouldAcceptExecutionStatus(currentStatus, nextStatus)
            ? nextStatus
            : currentStatus
        );
      }
    } catch (e) {
      console.error(
        `Error parsing ${SocketEvents.on_pipeline_status_update} event`,
        e
      );
    }
  });

  // Update the error count based on socket events.
  useSocketEvents(SocketEvents.on_error_count_update, (data: string) => {
    try {
      const payload: ErrorCountUpdatePayload = JSON.parse(data);
      if (payload.pipelineExecutionId === pipelineExecutionId) {
        setErrorCount(payload.errorCount);
        // Note: Error count is not typically stored in URL params as it's dynamic
        // but we could add it if needed: newSearchParams.set('error_count', payload.errorCount.toString());
      }
    } catch (e) {
      console.error(
        `Error parsing ${SocketEvents.on_error_count_update} event`,
        e
      );
    }
  });

  // Request logs when the component mounts and clean up when it unmounts.
  useEffect(() => {
    const toggleOnIdentifier = JSON.stringify({
      orchestrationId: orchestrationId,
      groupExecutionId: effectiveGroupExecutionId,
      pipelineId: pipelineMetadataId,
      pipelineExecutionId: pipelineExecutionId,
      toggle: true,
    });
    safeEmit(SocketEvents.monitor_pipeline_logs, toggleOnIdentifier);

    return () => {
      const toggleOffIdentifier = JSON.stringify({
        orchestrationId: orchestrationId,
        groupExecutionId: effectiveGroupExecutionId,
        pipelineId: pipelineMetadataId,
        pipelineExecutionId: pipelineExecutionId,
        toggle: false,
      });
      safeEmit(SocketEvents.monitor_pipeline_logs, toggleOffIdentifier);
    };
  }, [
    orchestrationId,
    effectiveGroupExecutionId,
    pipelineMetadataId,
    pipelineExecutionId,
    safeEmit,
  ]);

  useEffect(() => {
    setLogs([]);
    setErrorCount(0);
  }, [pipelineExecutionId, pipelineMetadataId]);

  useEffect(() => {
    setStatus(
      normalizeExecutionStatus(
        initialStatusParam || 'RUNNING'
      ) as PipelineStatus
    );
    setDuration(initialDurationParam ? parseInt(initialDurationParam, 10) : 0);
  }, [pipelineExecutionId, initialDurationParam, initialStatusParam]);

  useEffect(() => {
    if (!effectiveGroupExecutionId) return;

    const toggleOnPayload = JSON.stringify({
      pipelineGroupExecutionId: effectiveGroupExecutionId,
      toggle: true,
    });
    safeEmit(SocketEvents.monitor_pipeline_group_status, toggleOnPayload);

    return () => {
      const toggleOffPayload = JSON.stringify({
        pipelineGroupExecutionId: effectiveGroupExecutionId,
        toggle: false,
      });
      safeEmit(SocketEvents.monitor_pipeline_group_status, toggleOffPayload);
    };
  }, [effectiveGroupExecutionId, safeEmit]);

  // Auto-scroll the log viewer to the bottom when new logs arrive.
  useEffect(() => {
    if (terminalRef.current) {
      terminalRef.current.scrollTo({
        top: terminalRef.current.scrollHeight,
        behavior: 'smooth',
      });
    }
  }, [logs]);

  // Fetch instrument executions data for statistics and messages
  const {
    data: instrumentExecutionsData,
    isLoading: isLoadingInstrumentExecutions,
  } = useInstrumentExecutions(
    pipelineExecutionId ? [pipelineExecutionId] : null
  );

  const summaryParams = useMemo(
    () => ({
      orchestration_id: orchestrationId,
      group_execution_id: effectiveGroupExecutionId,
      pipeline_id: pipelineMetadataId,
      pipeline_execution_id: pipelineExecutionId,
      pipeline_name: pipelineShortName,
    }),
    [
      orchestrationId,
      pipelineExecutionId,
      effectiveGroupExecutionId,
      pipelineMetadataId,
      pipelineShortName,
    ]
  );
  const { data: artifactSummary, isLoading: isLoadingArtifactSummary } =
    useSWR<ArtifactExecutionSummary>(
      orchestrationId &&
        effectiveGroupExecutionId &&
        pipelineMetadataId &&
        pipelineExecutionId &&
        pipelineShortName
        ? ['get_pipeline_execution_summary', summaryParams]
        : null,
      ([type, params]) => sendQuery(null, { type, params }),
      {
        keepPreviousData: false,
        revalidateOnFocus: false,
        revalidateOnReconnect: false,
      }
    );

  const executionSummary = useMemo(() => {
    const statistics = instrumentExecutionsData?.statistics;
    const structured = artifactSummary?.available
      ? artifactSummary.statistics
      : null;
    if (!statistics) return structured;
    if (!structured) return statistics;

    const useNumber = (
      value: unknown,
      fallback: number | null | undefined
    ): number | null => {
      if (typeof value === 'number' && Number.isFinite(value)) return value;
      if (typeof value === 'string' && value.trim() !== '') {
        const parsed = Number(value.replace(/,/g, ''));
        if (Number.isFinite(parsed)) return parsed;
      }
      return fallback ?? null;
    };

    return {
      ...statistics,
      ...structured,
      rowsRead: useNumber(structured.rowsRead, statistics.rowsRead),
      rowsWritten: useNumber(structured.rowsWritten, statistics.rowsWritten),
      rowsSkipped: useNumber(structured.rowsSkipped, statistics.rowsSkipped),
      errorRowCount: useNumber(
        structured.errorRowCount,
        statistics.errorRowCount
      ),
      warningCount: useNumber(structured.warningCount, statistics.warningCount),
      isJobBatched: structured.isJobBatched ?? statistics.isJobBatched,
      dateStarted: structured.dateStarted ?? statistics.dateStarted,
      dateFinished: structured.dateFinished ?? statistics.dateFinished,
      retriesAttempted:
        structured.retriesAttempted ?? statistics.retriesAttempted,
      stages: structured.stages ?? statistics.stages,
    };
  }, [artifactSummary, instrumentExecutionsData?.statistics]);

  // If status is "running", increment the duration every second.
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout>;
    if (normalizeExecutionStatus(status) === 'RUNNING') {
      timer = setInterval(() => {
        setDuration((prevDuration) => prevDuration + 1000);
      }, 1000);
    }
    return () => {
      if (timer) clearInterval(timer);
    };
  }, [status]);

  return (
    <div>
      <LogCard
        isLoading={false}
        pipelineName={pipelineName}
        pipelineExecutionId={pipelineExecutionId}
        status={status}
        duration={duration}
        hasStatistics={!!executionSummary}
      />

      <ExecutionSummary
        summary={executionSummary ?? null}
        available={artifactSummary?.available ?? !!executionSummary}
        {...(artifactSummary?.message ? { message: artifactSummary.message } : {})}
        {...(artifactSummary?.provenance ? { provenance: artifactSummary.provenance } : {})}
        isLoading={isLoadingInstrumentExecutions || isLoadingArtifactSummary}
        durationMs={duration}
      />

      <Card className="bg-white border-slate-200">
        <CardContent className="p-0">
          <LogViewer
            logs={logs}
            pipelineMetadataId={pipelineMetadataId}
            pipelineExecutionId={pipelineExecutionId}
            orchestrationId={orchestrationId}
            {...(effectiveGroupExecutionId && {
              pipelineGroupExecutionId: effectiveGroupExecutionId,
            })}
            pipelineName={pipelineName}
          />
        </CardContent>
      </Card>
    </div>
  );
}
