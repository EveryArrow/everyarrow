import { describe, expect, it } from 'vitest';
import type { FilterSettings } from '../models/Perch';
import {
  buildProjectLogsParams,
  buildProjectOperationsScope,
  groupProjectRunsForGrid,
  requireProjectLogs,
  requireProjectMetrics,
  requireProjectRuns,
  type ProjectRun,
} from './projectOperations';

const filters: FilterSettings = {
  environment: 'prod',
  application_name: 'DITTOE',
  system_name: 'engine',
  start_date: '2026-08-03T00:00:00Z',
  end_date: '2026-08-04T00:00:00Z',
  hide_internal_traffic: true,
};

const run = (projectId = 'project-1'): ProjectRun => ({
  execution_id: 'execution-1',
  project_id: projectId,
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
});

describe('project Operations contract', () => {
  it('composes project scope with the internal-traffic filter', () => {
    expect(buildProjectOperationsScope('project-1', filters)).toEqual({
      project_id: 'project-1',
      start_time: '2026-08-03T00:00:00Z',
      end_time: '2026-08-04T00:00:00Z',
      hide_internal_traffic: true,
    });
  });

  it('scopes log detail by project and execution', () => {
    expect(buildProjectLogsParams('project-1', 'execution-1')).toEqual({
      project_id: 'project-1',
      execution_id: 'execution-1',
      limit: 1000,
    });
  });

  it('rejects cross-project runs, metrics, and logs', () => {
    expect(() => requireProjectRuns('project-1', [run('project-2')])).toThrow(
      'cross-project data'
    );
    expect(() =>
      requireProjectMetrics('project-1', { project_id: 'project-2' })
    ).toThrow('cross-project data');
    expect(() =>
      requireProjectLogs('project-1', 'execution-1', {
        project_id: 'project-2',
        execution_id: 'execution-1',
      })
    ).toThrow('cross-project data');
  });

  it('keeps grid detail links inside the project workspace', () => {
    const groups = groupProjectRunsForGrid('project-1', [run()]);

    expect(groups[0]).toMatchObject({
      unit_id: 'job-1',
      parent_unit_id: null,
      unit_type: 'job',
      name: 'Load orders',
    });
    expect(groups[0].executions[0].execution_id).toBe('execution-1');
    expect(groups[0].executions[0].detailsUrl).toContain(
      '/projects/project-1?'
    );
    expect(groups[0].executions[0].detailsUrl).toContain('node=logs');
    expect(groups[0].executions[0].detailsUrl).toContain(
      'execution_id=execution-1'
    );
  });
});
