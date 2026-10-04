import type { InstrumentExecutionStatistics } from '../../../../../hooks/useInstrumentExecutions';

export const NO_LOGS_FOUND_STRING = 'No logs found...';

const parseLogNumber = (value: string): number =>
  parseInt(value.replace(/,/g, ''), 10);

export const parseExecutionSummaryFromLogs = (
  logs: string[],
  durationMs: number,
  errorCount: number
): InstrumentExecutionStatistics | null => {
  if (
    logs.length === 0 ||
    (logs.length === 1 && logs[0] === NO_LOGS_FOUND_STRING)
  ) {
    return null;
  }

  let rowsRead: number | null = null;
  let rowsWritten: number | null = null;
  let parsedErrorCount: number | null = errorCount > 0 ? errorCount : null;
  let warningCount = 0;
  const skippedRows = new Set<number>();
  const compactLogs = logs.join('').replace(/\s+/g, '');
  const summaryMatch = compactLogs.match(
    /Executionsummary.*?rowsRead=([\d,]+).*?rowsWritten=([\d,]+).*?errorRows=([\d,]+)/i
  );
  if (summaryMatch) {
    rowsRead = parseLogNumber(summaryMatch[1]);
    rowsWritten = parseLogNumber(summaryMatch[2]);
    parsedErrorCount = parseLogNumber(summaryMatch[3]);
  }

  logs.forEach((log) => {
    const readMatch = log.match(
      /Total records in the source resource:\s*([\d,]+)/i
    );
    if (readMatch) rowsRead = parseLogNumber(readMatch[1]);

    const writtenMatch =
      log.match(
        /(?:rows|records)\s+(?:written|inserted|upserted|loaded)[:=]?\s*([\d,]+)/i
      ) ??
      log.match(
        /(?:written|inserted|upserted|loaded)\s+([\d,]+)\s+(?:rows|records)/i
      );
    if (writtenMatch) rowsWritten = parseLogNumber(writtenMatch[1]);

    const errorMatch = log.match(/Total Error Count:\s*([\d,]+)/i);
    if (errorMatch) parsedErrorCount = parseLogNumber(errorMatch[1]);

    const skippedMatch = log.match(
      /Row\s+(\d+)\s+has\s+\d+\s+columns.*Row will be skipped\./i
    );
    if (skippedMatch) skippedRows.add(parseInt(skippedMatch[1], 10));

    if (/\bWARN\b|\bWARNING\b/i.test(log)) warningCount += 1;
  });

  const rowsSkipped = skippedRows.size > 0 ? skippedRows.size : null;
  const errorRowCount = parsedErrorCount ?? 0;
  if (
    rowsRead === null &&
    rowsWritten === null &&
    rowsSkipped === null &&
    parsedErrorCount === null &&
    warningCount === 0 &&
    durationMs <= 0
  ) {
    return null;
  }

  return {
    rowsRead,
    rowsWritten,
    rowsSkipped,
    errorRowCount,
    warningCount,
    rowsWrittenInferred: false,
    isJobBatched: null,
    dateStarted: null,
    dateFinished: null,
    retriesAttempted: null,
    stages: null,
  };
};
