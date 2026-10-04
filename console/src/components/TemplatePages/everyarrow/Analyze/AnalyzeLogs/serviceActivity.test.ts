import { describe, expect, it } from 'vitest';
import {
  buildActivityBuckets,
  normalizeServiceActivity,
} from './serviceActivity';

describe('normalizeServiceActivity', () => {
  it('flattens and sorts Perch job executions without exposing request params', () => {
    const activity = normalizeServiceActivity([
      {
        application: 'EveryArrow',
        system: 'Event Manager',
        job: 'older_service',
        executions: [
          {
            id: 'older',
            start_at: '2026-07-15T10:00:00',
            successful: true,
            statistics: { rows: 4 },
          },
        ],
      },
      {
        application: 'EveryArrow',
        system: 'Event Manager',
        job: 'newer_service',
        executions: [
          {
            id: 'newer',
            start_at: '2026-07-15T11:00:00',
            successful: false,
            exception: 'Access denied',
            details: { message: 'Connection refused', attempt: 2 },
            environment: 'Dev Int',
            statistics: {
              orchestration_id: 'orch-1',
              group_execution_id: 'group-1',
              pipeline_execution_id: 'pipeline-1',
            },
          },
        ],
      },
    ]);

    expect(activity).toHaveLength(2);
    expect(activity[0]).toMatchObject({
      id: 'newer',
      job: 'newer_service',
      failed: true,
      environment: 'Dev Int',
      orchestrationId: 'orch-1',
      groupExecutionId: 'group-1',
      pipelineExecutionId: 'pipeline-1',
    });
    expect(activity[0].details).toContain('Access denied');
    expect(activity[0].details).toContain('Connection refused');
    expect(activity[1].details).toContain('"rows": 4');
  });

  it('ignores malformed response rows', () => {
    expect(normalizeServiceActivity({ error: 'denied' })).toEqual([]);
    expect(normalizeServiceActivity([null, { executions: 'invalid' }])).toEqual(
      []
    );
  });

  it('groups activity for the chart', () => {
    const activity = normalizeServiceActivity([
      {
        application: 'EveryArrow',
        system: 'Event Manager',
        job: 'service',
        executions: [
          { id: '1', start_at: '2026-07-15T10:01:00', successful: true },
          { id: '2', start_at: '2026-07-15T10:20:00', successful: false },
          { id: '3', start_at: '2026-07-15T11:00:00', successful: true },
        ],
      },
    ]);

    expect(buildActivityBuckets(activity)).toMatchObject([
      { key: '2026-07-15T10', successful: 1, failed: 1, total: 2 },
      { key: '2026-07-15T11', successful: 1, failed: 0, total: 1 },
    ]);
  });
});
