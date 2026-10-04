import { describe, expect, it } from 'vitest';
import { selectOrchestration } from './orchestrationSearchParams';

describe('selectOrchestration', () => {
  it('clears execution state when changing orchestrations', () => {
    const params = new URLSearchParams({
      orchestration_id: 'old-group',
      group_execution_id: 'old-group-execution',
      metadata_id: 'old-metadata',
      execution_id: 'old-execution',
      pipeline_metadata_id: 'old-pipeline-metadata',
      pipeline_execution_id: 'old-pipeline-execution',
      workspace_tab: 'pipeline-graph',
    });

    const result = selectOrchestration(params, 'new-group');

    expect(result.get('orchestration_id')).toBe('new-group');
    expect(result.get('workspace_tab')).toBe('pipeline-graph');
    expect(result.get('group_execution_id')).toBeNull();
    expect(result.get('metadata_id')).toBeNull();
    expect(result.get('execution_id')).toBeNull();
    expect(result.get('pipeline_metadata_id')).toBeNull();
    expect(result.get('pipeline_execution_id')).toBeNull();
  });

  it('also clears execution state when clearing the orchestration', () => {
    const result = selectOrchestration(
      new URLSearchParams({
        orchestration_id: 'group',
        group_execution_id: 'execution',
      })
    );

    expect(result.get('orchestration_id')).toBeNull();
    expect(result.get('group_execution_id')).toBeNull();
  });
});
