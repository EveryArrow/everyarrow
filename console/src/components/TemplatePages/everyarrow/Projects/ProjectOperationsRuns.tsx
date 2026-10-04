import { RefreshCw } from 'lucide-react';
import { useMemo } from 'react';
import PipelinesLatestExecutionsGrid from '../Analyze/AnalyzeReports/PipelinesLatestExecutionsGrid';
import PerchInternalTrafficToggle from '../../../ToolbarRender/PerchInternalTrafficToggle';
import { usePerchStore } from '../../../../store/perchStore';
import { groupProjectRunsForGrid } from '../../../../projects/projectOperations';
import { useProjectRuns } from '../../../../projects/useProjectOperations';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';

export default function ProjectOperationsRuns({
  projectId,
}: {
  projectId: string;
}) {
  const { filterSettings } = usePerchStore();
  const runs = useProjectRuns(projectId, filterSettings);
  const gridData = useMemo(
    () => groupProjectRunsForGrid(projectId, runs.data || []),
    [projectId, runs.data]
  );

  return (
    <section className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Project runs</div>
            <div className="text-xs text-slate-300">
              Canonical Perch executions with authoritative project correlation
            </div>
          </div>
        }
      >
        <PerchInternalTrafficToggle inverted />
        <WorkspaceToolbarButton
          onClick={() => void runs.mutate()}
          disabled={runs.isLoading || runs.isValidating}
        >
          <RefreshCw
            className={`h-4 w-4 ${runs.isValidating ? 'animate-spin' : ''}`}
          />
          Refresh
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>

      {runs.isLoading ? (
        <ProjectOperationsState message="Loading project runs..." />
      ) : runs.error ? (
        <ProjectOperationsState
          error
          message={`Project run correlation failed: ${runs.error.message}`}
        />
      ) : gridData.length === 0 ? (
        <ProjectOperationsState message="No project runs match the selected time range and traffic filter." />
      ) : (
        <div className="p-4">
          <PipelinesLatestExecutionsGrid data={gridData} />
        </div>
      )}
    </section>
  );
}

export function ProjectOperationsState({
  message,
  error = false,
}: {
  message: string;
  error?: boolean;
}) {
  return (
    <div
      className={`m-5 rounded-lg border p-6 text-sm ${error ? 'border-rose-200 bg-rose-50 text-rose-900' : 'border-dashed border-slate-300 text-slate-600'}`}
    >
      {message}
    </div>
  );
}
