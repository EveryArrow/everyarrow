import { RefreshCw } from 'lucide-react';
import Statistics from '../Analyze/AnalyzeReports/Statistics';
import PerchInternalTrafficToggle from '../../../ToolbarRender/PerchInternalTrafficToggle';
import { usePerchStore } from '../../../../store/perchStore';
import { useProjectMetrics } from '../../../../projects/useProjectOperations';
import {
  WorkspaceToolbar,
  WorkspaceToolbarButton,
} from '../../../WorkspaceToolbar';
import { ProjectOperationsState } from './ProjectOperationsRuns';

const formatDuration = (value: number | null) =>
  value === null ? 'Unavailable' : `${Math.round(value).toLocaleString()} ms`;

export default function ProjectOperationsMetrics({
  projectId,
}: {
  projectId: string;
}) {
  const { filterSettings } = usePerchStore();
  const metrics = useProjectMetrics(projectId, filterSettings);

  return (
    <section className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
      <WorkspaceToolbar
        primary={
          <div className="text-white">
            <div className="text-sm font-semibold">Project metrics</div>
            <div className="text-xs text-slate-300">
              Aggregates from the same canonical Perch execution population
            </div>
          </div>
        }
      >
        <PerchInternalTrafficToggle inverted />
        <WorkspaceToolbarButton
          onClick={() => void metrics.mutate()}
          disabled={metrics.isLoading || metrics.isValidating}
        >
          <RefreshCw
            className={`h-4 w-4 ${metrics.isValidating ? 'animate-spin' : ''}`}
          />
          Refresh
        </WorkspaceToolbarButton>
      </WorkspaceToolbar>

      {metrics.isLoading ? (
        <ProjectOperationsState message="Loading project metrics..." />
      ) : metrics.error ? (
        <ProjectOperationsState
          error
          message={`Project metric correlation failed: ${metrics.error.message}`}
        />
      ) : !metrics.data ? (
        <ProjectOperationsState message="No project metrics are available for the selected scope." />
      ) : (
        <div className="p-4">
          <Statistics
            statistics={[
              { key: 'Total runs', value: metrics.data.total_runs },
              { key: 'Running', value: metrics.data.running_runs },
              { key: 'Successful', value: metrics.data.successful_runs },
              { key: 'Failed', value: metrics.data.failed_runs },
              { key: 'Success rate', value: `${metrics.data.success_rate}%` },
              { key: 'Rows', value: metrics.data.rows.toLocaleString() },
              { key: 'Bytes', value: metrics.data.bytes.toLocaleString() },
              {
                key: 'Average duration',
                value: formatDuration(metrics.data.average_duration_ms),
              },
            ]}
          />
        </div>
      )}
    </section>
  );
}
