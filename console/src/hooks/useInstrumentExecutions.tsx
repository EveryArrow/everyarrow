import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';

export interface InstrumentExecutionStage {
  stageName: string;
  startTime: string | null;
  stopTime: string | null;
  rowsProcessed: number | null;
  rowsErrored: number | null;
}

export interface InstrumentExecutionStatistics {
  rowsRead: number | null;
  rowsWritten: number | null;
  rowsSkipped?: number | null;
  errorRowCount: number | null;
  warningCount?: number | null;
  rowsWrittenInferred?: boolean;
  isJobBatched: boolean | null;
  dateStarted: string | null;
  dateFinished: string | null;
  retriesAttempted: number | null;
  stages: InstrumentExecutionStage[] | null;
}

export type ExecutionStatisticProvenance =
  'reported' | 'derived' | 'estimated' | 'unavailable';

export type ExecutionSummaryProvenance = Partial<
  Record<
    keyof InstrumentExecutionStatistics | 'processingTimeMs',
    ExecutionStatisticProvenance
  >
>;

export interface InstrumentExecutionsResponse {
  messages: string[];
  statistics: InstrumentExecutionStatistics | null;
}

interface InstrumentExecutionApiResponse {
  id: string;
  instrument_unit_id: string;
  start_time: string;
  end_time: string;
  runtime_env: string;
  custom_json_object: {
    messages: string[];
    statistics: InstrumentExecutionStatistics;
  };
  parent_id: string;
}

const useInstrumentExecutions = (executionIds: string[] | null) => {
  return useSWR<InstrumentExecutionsResponse>(
    executionIds && executionIds.length > 0
      ? ['get_instrument_executions', { ids: executionIds }]
      : null,
    async ([type, params]) => {
      const response: InstrumentExecutionApiResponse[] = await sendQuery(null, {
        type,
        params,
      });
      // Extract custom_json_object from the first execution
      if (response && response.length > 0 && response[0].custom_json_object) {
        return response[0].custom_json_object;
      }
      return { messages: [], statistics: null };
    },
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useInstrumentExecutions;
