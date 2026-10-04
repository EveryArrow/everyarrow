import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type {
  ProjectMetrics,
  ProjectRun,
} from '../../../../projects/projectOperations';

const { useProjectRuns, useProjectMetrics, useProjectLogs, usePerchStore } =
  vi.hoisted(() => ({
    useProjectRuns: vi.fn(),
    useProjectMetrics: vi.fn(),
    useProjectLogs: vi.fn(),
    usePerchStore: vi.fn(),
  }));

vi.mock('../../../../projects/useProjectOperations', () => ({
  useProjectRuns,
  useProjectMetrics,
  useProjectLogs,
}));
vi.mock('../../../../store/perchStore', () => ({ usePerchStore }));
vi.mock('../Analyze/AnalyzeReports/PipelinesLatestExecutionsGrid', () => ({
  default: ({ data }: { data: unknown[] }) => <div>Run grid {data.length}</div>,
}));
vi.mock('../Analyze/AnalyzeReports/Statistics', () => ({
  default: ({ statistics }: { statistics: unknown[] }) => (
    <div>Metric cards {statistics.length}</div>
  ),
}));
vi.mock('../../../ToolbarRender/PerchInternalTrafficToggle', () => ({
  default: () => <label>Hide internal traffic</label>,
}));

import ProjectOperationsLogs from './ProjectOperationsLogs';
import ProjectOperationsMetrics from './ProjectOperationsMetrics';
import ProjectOperationsRuns from './ProjectOperationsRuns';

const run: ProjectRun = {
  execution_id: 'execution-1',
  project_id: 'project-1',
  job_id: 'job-1',
  parent_execution_id: null,
  job_name: 'Load orders',
  application_name: 'DITTOE',
  system_name: 'engine',
  start_time: '2026-08-04T00:00:00Z',
  end_time: '2026-08-04T00:01:00Z',
  duration_ms: 60000,
  status: 'SUCCEEDED',
  exception: null,
  runtime_env: 'dev',
  traffic_classification: 'customer_workload',
  statistics: { rows: 10 },
  retained_history: false,
};

const metrics: ProjectMetrics = {
  project_id: 'project-1',
  total_runs: 1,
  running_runs: 0,
  failed_runs: 0,
  successful_runs: 1,
  success_rate: 100,
  rows: 10,
  bytes: 100,
  average_duration_ms: 60000,
  latest_start_time: '2026-08-04T00:00:00Z',
};

const swrResult = (data: unknown) => ({
  data,
  error: undefined,
  isLoading: false,
  isValidating: false,
  mutate: vi.fn(),
});

describe('project Operations components', () => {
  beforeEach(() => {
    usePerchStore.mockReturnValue({
      filterSettings: {
        environment: null,
        application_name: null,
        system_name: null,
        start_date: null,
        end_date: null,
        hide_internal_traffic: false,
      },
    });
    useProjectRuns.mockReturnValue(swrResult([run]));
    useProjectMetrics.mockReturnValue(swrResult(metrics));
    useProjectLogs.mockReturnValue(
      swrResult({ ...run, messages: ['started', 'finished'] })
    );
  });

  it('shows project runs with visible traffic and refresh toolbar actions', () => {
    const markup = renderToStaticMarkup(
      <MemoryRouter>
        <ProjectOperationsRuns projectId="project-1" />
      </MemoryRouter>
    );

    expect(markup).toContain('Project runs');
    expect(markup).toContain('Hide internal traffic');
    expect(markup).toContain('Refresh');
    expect(markup).toContain('Run grid 1');
  });

  it('reuses metric cards for the authoritative project aggregate', () => {
    const markup = renderToStaticMarkup(
      <ProjectOperationsMetrics projectId="project-1" />
    );

    expect(markup).toContain('Project metrics');
    expect(markup).toContain('Hide internal traffic');
    expect(markup).toContain('Metric cards 8');
  });

  it('keeps execution log detail inside the project workspace', () => {
    const markup = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/?execution_id=execution-1']}>
        <ProjectOperationsLogs projectId="project-1" />
      </MemoryRouter>
    );

    expect(markup).toContain('Project logs');
    expect(markup).toContain('Hide internal traffic');
    expect(markup).toContain('started');
    expect(markup).toContain('finished');
  });
});
