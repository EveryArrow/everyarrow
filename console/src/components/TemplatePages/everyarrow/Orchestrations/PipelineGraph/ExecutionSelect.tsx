import { formatTimestamp } from '../../../../../lib/api';
import { InstrumentExecution } from '../../../../../models/everyarrow/InstrumentExecution';
import { cn } from '../../../../../utils';
import { Label } from '../../../../label';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '../../../../select';

interface ExecutionSelectProps {
  executions: InstrumentExecution[];
  selectedExecutionId: string | undefined;
  onSelectExecution: (executionId: string | undefined) => void;
  disabled: boolean;
}

function toTimestamp(value?: string | null) {
  if (!value) return 0;
  const parsed = new Date(value).getTime();
  return Number.isFinite(parsed) ? parsed : 0;
}

export function ExecutionSelect({
  executions,
  selectedExecutionId,
  onSelectExecution,
  disabled,
}: ExecutionSelectProps) {
  const safeExecutions: InstrumentExecution[] = Array.isArray(executions) ? executions : [];

  return (
    <div className="space-y-2">
      <Label htmlFor="execution" className="text-slate-900 font-medium">
        Execution
      </Label>
      <Select
        value={selectedExecutionId || ''}
        onValueChange={(value) =>
          onSelectExecution(value === 'none' ? undefined : value)
        }
        disabled={disabled}
      >
        <SelectTrigger
          id="execution"
          className="w-full bg-white border-slate-300 text-slate-900 h-10"
        >
          <SelectValue placeholder="Select an execution" />
        </SelectTrigger>
        <SelectContent className="bg-white border-slate-200 text-slate-900">
          {safeExecutions.length === 0 ? (
            <>
              <SelectItem
                value="none"
                className="text-slate-900 hover:bg-slate-100"
              >
                None
              </SelectItem>
              <SelectItem value="empty" disabled className="text-slate-500">
                No executions available
              </SelectItem>
            </>
          ) : (
            [...safeExecutions]
              .sort((a, b) => {
                const dateA = toTimestamp(a.start_time);
                const dateB = toTimestamp(b.start_time);
                return dateB - dateA;
              })
              .map((execution) => {
                const isRunning = !execution.end_time;
                let status = isRunning ? 'RUNNING' : 'COMPLETED';

                if (execution.exception) {
                  status = 'FAILED';
                }

                return (
                  <SelectItem
                    key={execution.id}
                    value={execution.id}
                    className="text-slate-900 hover:bg-slate-100"
                  >
                    <div className="flex items-center">
                      <span
                        className={cn(
                          'w-2 h-2 rounded-full mr-2',
                          status === 'RUNNING'
                            ? 'bg-blue-500'
                            : status === 'FAILED'
                              ? 'bg-red-500'
                              : 'bg-green-500'
                        )}
                      />
                      {`${formatTimestamp(execution.start_time)} - ${status.replace('_', ' ').toUpperCase()}`}
                    </div>
                  </SelectItem>
                );
              })
          )}
        </SelectContent>
      </Select>
    </div>
  );
}
