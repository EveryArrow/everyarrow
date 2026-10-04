import { Card, CardContent, CardHeader, CardTitle } from '../../../../card';
import { Skeleton } from '../../../../skeleton';
import {
  BarChart3,
  Clock,
  AlertTriangle,
  CheckCircle2,
  Info,
} from 'lucide-react';
import { formatDuration } from '../../../../../lib/utils';
import {
  ExecutionStatisticProvenance,
  ExecutionSummaryProvenance,
  InstrumentExecutionStatistics,
} from '../../../../../hooks/useInstrumentExecutions';

// Format timestamp to show microseconds
const formatTimestampWithMicroseconds = (timestamp: string): string => {
  // Parse the timestamp string (format: "2025-11-10 11:14:45.651634")
  const parts = timestamp.split(' ');
  if (parts.length !== 2) return timestamp;

  const [date, time] = parts;
  const timeParts = time.split('.');
  if (timeParts.length !== 2) return timestamp;

  const [hms, microseconds] = timeParts;
  return `${date} ${hms}.${microseconds}`;
};

// Calculate duration with microseconds precision
const calculateDurationWithMicroseconds = (
  startTime: string,
  stopTime: string
): string => {
  // Parse timestamps (format: "2025-11-10 11:14:45.651634")
  const parseTimestamp = (timestamp: string): number => {
    const [datePart, timePart] = timestamp.split(' ');
    const [year, month, day] = datePart.split('-').map(Number);
    const [time, microseconds] = timePart.split('.');
    const [hours, minutes, seconds] = time.split(':').map(Number);

    const date = new Date(year, month - 1, day, hours, minutes, seconds);
    const milliseconds = date.getTime();
    const microsecondsNum = parseInt(microseconds, 10);

    return milliseconds * 1000 + microsecondsNum; // Total microseconds
  };

  const startMicros = parseTimestamp(startTime);
  const stopMicros = parseTimestamp(stopTime);
  const durationMicros = stopMicros - startMicros;

  const seconds = Math.floor(durationMicros / 1000000);
  const remainingMicros = durationMicros % 1000000;
  const milliseconds = Math.floor(remainingMicros / 1000);
  const microseconds = remainingMicros % 1000;

  if (seconds > 0) {
    return `${seconds}s ${milliseconds}ms ${microseconds}μs`;
  } else if (milliseconds > 0) {
    return `${milliseconds}ms ${microseconds}μs`;
  } else {
    return `${microseconds}μs`;
  }
};

interface ExecutionSummaryProps {
  summary: Partial<InstrumentExecutionStatistics> | null | undefined;
  available?: boolean;
  message?: string;
  provenance?: ExecutionSummaryProvenance;
  isLoading: boolean;
  durationMs?: number;
}

const formatCount = (value: number | null | undefined): string =>
  value === null || value === undefined
    ? 'Unavailable'
    : value.toLocaleString();

const Provenance = ({ value }: { value?: ExecutionStatisticProvenance | undefined }) => (
  <span className="ml-1 text-[11px] font-medium uppercase tracking-wide text-slate-500">
    {value ?? 'unavailable'}
  </span>
);

export const resolveProcessingTimeProvenance = (
  value: ExecutionStatisticProvenance | undefined,
  dateStarted: string | null | undefined,
  dateFinished: string | null | undefined
): ExecutionStatisticProvenance | undefined =>
  value ?? (dateStarted && dateFinished ? 'reported' : undefined);

export function ExecutionSummary({
  summary,
  available = true,
  message,
  provenance = {},
  isLoading,
  durationMs = 0,
}: ExecutionSummaryProps) {
  if (isLoading) {
    return (
      <Card className="bg-white border-slate-200">
        <CardHeader className="pb-3">
          <CardTitle className="text-lg font-medium flex items-center">
            <BarChart3 className="h-5 w-5 mr-2 text-slate-700" />
            Execution Summary
          </CardTitle>
        </CardHeader>
        <CardContent className="pt-0">
          <div className="grid grid-cols-4 gap-4">
            {[...Array(8)].map((_, i) => (
              <div key={i}>
                <Skeleton className="h-4 w-20 mb-2" />
                <Skeleton className="h-6 w-24" />
              </div>
            ))}
          </div>
        </CardContent>
      </Card>
    );
  }

  if (!available || !summary) {
    return (
      <Card className="bg-white border-slate-200">
        <CardHeader className="pb-3">
          <CardTitle className="text-lg font-medium flex items-center">
            <BarChart3 className="h-5 w-5 mr-2 text-slate-700" />
            Execution Summary
          </CardTitle>
        </CardHeader>
        <CardContent className="pt-0 text-sm text-slate-600">
          {message || 'Summary not reported'}
        </CardContent>
      </Card>
    );
  }

  const calculateDuration = () => {
    if (!summary.dateStarted || !summary.dateFinished) return durationMs;
    const start = new Date(summary.dateStarted).getTime();
    const end = new Date(summary.dateFinished).getTime();
    return end - start;
  };

  const duration = calculateDuration();
  const processingTimeProvenance = resolveProcessingTimeProvenance(
    provenance.processingTimeMs,
    summary.dateStarted,
    summary.dateFinished
  );

  return (
    <Card className="bg-white border-slate-200">
      <CardHeader className="pb-3">
        <CardTitle className="text-lg font-medium flex items-center">
          <BarChart3 className="h-5 w-5 mr-2 text-slate-700" />
          Execution Summary
        </CardTitle>
      </CardHeader>
      <CardContent className="pt-0 space-y-6">
        {/* Main Statistics */}
        <div className="grid grid-cols-4 gap-4">
          <div>
            <p className="text-sm font-medium text-slate-500 flex items-center gap-1">
              <CheckCircle2 className="h-4 w-4" />
              Rows Read
            </p>
            <p className="text-base font-semibold text-slate-900">
              {formatCount(summary.rowsRead)}
              <Provenance value={provenance.rowsRead} />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500 flex items-center gap-1">
              <CheckCircle2 className="h-4 w-4" />
              Rows Written
            </p>
            <p className="text-base font-semibold text-slate-900">
              {formatCount(summary.rowsWritten)}
              <Provenance
                value={
                  summary.rowsWrittenInferred
                    ? 'estimated'
                    : provenance.rowsWritten
                }
              />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500 flex items-center gap-1">
              <AlertTriangle className="h-4 w-4" />
              Skipped Rows
            </p>
            <p
              className={`text-base font-semibold ${
                summary.rowsSkipped && summary.rowsSkipped > 0
                  ? 'text-yellow-700'
                  : 'text-slate-900'
              }`}
            >
              {formatCount(summary.rowsSkipped)}
              <Provenance value={provenance.rowsSkipped} />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500 flex items-center gap-1">
              <AlertTriangle className="h-4 w-4" />
              Error Rows
            </p>
            <p
              className={`text-base font-semibold ${
                summary.errorRowCount && summary.errorRowCount > 0
                  ? 'text-red-600'
                  : 'text-slate-900'
              }`}
            >
              {formatCount(summary.errorRowCount)}
              <Provenance value={provenance.errorRowCount} />
            </p>
          </div>
        </div>

        {/* Additional Info */}
        <div className="grid grid-cols-4 gap-4">
          <div>
            <p className="text-sm font-medium text-slate-500 flex items-center gap-1">
              <Info className="h-4 w-4" />
              Warnings
            </p>
            <p
              className={`text-base font-semibold ${
                summary.warningCount && summary.warningCount > 0
                  ? 'text-yellow-700'
                  : 'text-slate-900'
              }`}
            >
              {formatCount(summary.warningCount)}
              <Provenance value={provenance.warningCount} />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500 flex items-center gap-1">
              <Clock className="h-4 w-4" />
              Processing Time
            </p>
            <p className="text-base font-semibold text-slate-900">
              {duration ? formatDuration(duration) : 'Unavailable'}
              <Provenance value={processingTimeProvenance} />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500">Batched Job</p>
            <p className="text-base font-semibold text-slate-900">
              {summary.isJobBatched !== null &&
              summary.isJobBatched !== undefined
                ? summary.isJobBatched
                  ? 'Yes'
                  : 'No'
                : 'Unavailable'}
              <Provenance value={provenance.isJobBatched} />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500">Retries</p>
            <p className="text-base font-semibold text-slate-900">
              {summary.retriesAttempted ?? 'Unavailable'}
              <Provenance value={provenance.retriesAttempted} />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500">Started</p>
            <p className="text-base font-semibold text-slate-900 text-xs">
              {summary.dateStarted
                ? formatTimestampWithMicroseconds(summary.dateStarted)
                : 'Unavailable'}
              <Provenance value={provenance.dateStarted} />
            </p>
          </div>
          <div>
            <p className="text-sm font-medium text-slate-500">Finished</p>
            <p className="text-base font-semibold text-slate-900 text-xs">
              {summary.dateFinished
                ? formatTimestampWithMicroseconds(summary.dateFinished)
                : 'Unavailable'}
              <Provenance value={provenance.dateFinished} />
            </p>
          </div>
        </div>

        {/* Stages */}
        {summary.stages && summary.stages.length > 0 && (
          <div>
            <h4 className="text-sm font-medium text-slate-700 mb-3">
              Pipeline Stages
            </h4>
            <div className="space-y-2">
              {summary.stages.map((stage, index) => {
                const stageDuration =
                  stage.startTime && stage.stopTime
                    ? calculateDurationWithMicroseconds(
                        stage.startTime,
                        stage.stopTime
                      )
                    : null;

                return (
                  <div
                    key={index}
                    className="border border-slate-200 rounded-lg p-3 bg-slate-50"
                  >
                    <div className="flex items-center justify-between mb-2">
                      <h5 className="font-medium text-slate-900">
                        {stage.stageName}
                      </h5>
                      <span className="text-sm text-slate-600">
                        {stageDuration || 'N/A'}
                      </span>
                    </div>
                    <div className="grid grid-cols-4 gap-3 text-sm">
                      <div>
                        <span className="text-slate-500">Processed:</span>
                        <span className="ml-1 font-medium text-slate-900">
                          {stage.rowsProcessed?.toLocaleString() ?? 'N/A'}
                        </span>
                      </div>
                      <div>
                        <span className="text-slate-500">Errored:</span>
                        <span
                          className={`ml-1 font-medium ${
                            stage.rowsErrored && stage.rowsErrored > 0
                              ? 'text-red-600'
                              : 'text-slate-900'
                          }`}
                        >
                          {stage.rowsErrored?.toLocaleString() ?? 'N/A'}
                        </span>
                      </div>
                      <div>
                        <span className="text-slate-500">Started:</span>
                        <span className="ml-1 font-medium text-slate-900 text-xs">
                          {stage.startTime
                            ? formatTimestampWithMicroseconds(stage.startTime)
                            : 'N/A'}
                        </span>
                      </div>
                      <div>
                        <span className="text-slate-500">Stopped:</span>
                        <span className="ml-1 font-medium text-slate-900 text-xs">
                          {stage.stopTime
                            ? formatTimestampWithMicroseconds(stage.stopTime)
                            : 'N/A'}
                        </span>
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
