import { InstrumentExecution } from '../models/everyarrow/InstrumentExecution';

// Helper function to calculate execution duration in milliseconds
export function calculateExecutionDuration(
  execution: InstrumentExecution
): number {
  const startTime = new Date(execution.start_time).getTime();

  if (execution.end_time) {
    const endTime = new Date(execution.end_time).getTime();
    return endTime - startTime;
  } else {
    // If execution is still running, calculate duration up to now
    return Date.now() - startTime;
  }
}

// Function to format a timestamp into a readable date/time string
export function formatTimestamp(timestamp: string | undefined): string {
  if (!timestamp) return 'N/A';

  return new Date(timestamp).toLocaleString();
}
