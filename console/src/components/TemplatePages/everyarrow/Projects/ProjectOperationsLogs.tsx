import { RefreshCw } from 'lucide-react';
import { useSearchParams } from 'react-router-dom';
import PerchInternalTrafficToggle from '../../../ToolbarRender/PerchInternalTrafficToggle';
import { usePerchStore } from '../../../../store/perchStore';
import {
  useProjectLogs,
  useProjectRuns,
} from '../../../../projects/useProjectOperations';
import type { ProjectRun } from '../../../../projects/projectOperations';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import { ProjectOperationsState } from './ProjectOperationsRuns';

export default function ProjectOperationsLogs({
  projectId,
}: {
  projectId: string;
}) {
  const { filterSettings } = usePerchStore();
  const [searchParams, setSearchParams] = useSearchParams();
  const selectedExecutionId = searchParams.get('execution_id');
  const runs = useProjectRuns(projectId, filterSettings);
  const selectedRun = runs.data?.find(
    (run) => run.execution_id === selectedExecutionId
  );
  const logs = useProjectLogs(projectId, selectedRun?.execution_id || null);

  const selectRun = (executionId: string) => {
    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current);
        next.set('execution_id', executionId);
        return next;
      },
      { replace: true }
    );
  };

  const refresh = () =>
    Promise.all([
      runs.mutate(),
      selectedRun ? logs.mutate() : Promise.resolve(),
    ]);

  return (
    <section className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Project logs</div>
            <div className="text-xs text-slate-300">
              Bounded message tails for project-correlated executions
            </div>
          </div>
        }
      >
        <PerchInternalTrafficToggle inverted />
        <WorkspaceToolbarButton
          onClick={() => void refresh()}
          disabled={runs.isLoading || runs.isValidating || logs.isValidating}
        >
          <RefreshCw
            className={`h-4 w-4 ${runs.isValidating || logs.isValidating ? 'animate-spin' : ''}`}
          />
          Refresh
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>

      {runs.isLoading ? (
        <ProjectOperationsState message="Loading project execution index..." />
      ) : runs.error ? (
        <ProjectOperationsState
          error
          message={`Project run correlation failed: ${runs.error.message}`}
        />
      ) : (runs.data || []).length === 0 ? (
        <ProjectOperationsState message="No project runs match the selected time range and traffic filter." />
      ) : (
        <div className="grid min-h-[520px] md:grid-cols-[320px_minmax(0,1fr)]">
          <aside className="max-h-[calc(100vh-220px)] overflow-auto border-r border-slate-200 bg-slate-50">
            {(runs.data || []).map((run) => (
              <RunChoice
                key={run.execution_id}
                run={run}
                selected={run.execution_id === selectedRun?.execution_id}
                onSelect={() => selectRun(run.execution_id)}
              />
            ))}
          </aside>
          <div className="min-w-0 p-5">
            {!selectedExecutionId ? (
              <ProjectOperationsState message="Select a project run to load its bounded message tail." />
            ) : !selectedRun ? (
              <ProjectOperationsState
                error
                message="The requested execution is not in this project's current time and traffic scope."
              />
            ) : logs.isLoading ? (
              <ProjectOperationsState message="Loading project logs..." />
            ) : logs.error ? (
              <ProjectOperationsState
                error
                message={`Project log correlation failed: ${logs.error.message}`}
              />
            ) : (
              <RunLogDetail
                run={selectedRun}
                messages={logs.data?.messages || []}
              />
            )}
          </div>
        </div>
      )}
    </section>
  );
}

function RunChoice({
  run,
  selected,
  onSelect,
}: {
  run: ProjectRun;
  selected: boolean;
  onSelect: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onSelect}
      className={`block w-full border-b border-slate-200 p-4 text-left ${selected ? 'bg-orange-100' : 'hover:bg-white'}`}
    >
      <div className="flex items-center justify-between gap-2">
        <span className="truncate font-medium text-slate-950">
          {run.job_name}
        </span>
        <span className="text-xs font-semibold text-slate-600">
          {run.status}
        </span>
      </div>
      <div className="mt-1 truncate text-xs text-slate-600">
        {run.application_name} / {run.system_name}
      </div>
      <div className="mt-1 text-xs text-slate-500">
        {new Date(run.start_time).toLocaleString()}
      </div>
    </button>
  );
}

function RunLogDetail({
  run,
  messages,
}: {
  run: ProjectRun;
  messages: unknown[];
}) {
  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-lg font-semibold text-slate-950">{run.job_name}</h2>
        <p className="mt-1 font-mono text-xs text-slate-600">
          {run.execution_id}
        </p>
      </div>
      {run.exception && (
        <pre className="max-h-48 overflow-auto whitespace-pre-wrap rounded-lg bg-rose-950 p-4 text-xs text-rose-100">
          {run.exception}
        </pre>
      )}
      {messages.length === 0 ? (
        <ProjectOperationsState message="This execution has no recorded messages." />
      ) : (
        <div className="space-y-2">
          {messages.map((message, index) => (
            <pre
              key={`${run.execution_id}-${index}`}
              className="overflow-auto whitespace-pre-wrap rounded-md bg-slate-950 p-3 text-xs leading-5 text-slate-100"
            >
              {typeof message === 'string'
                ? message
                : JSON.stringify(message, null, 2)}
            </pre>
          ))}
        </div>
      )}
    </div>
  );
}
