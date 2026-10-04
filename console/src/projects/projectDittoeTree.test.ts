import { describe, expect, it } from 'vitest';
import {
  buildProjectDittoeTreeNodes,
  orchestrationNodeId,
  parseOrchestrationNodeId,
  parsePipelineNodeId,
  pipelineNodeId,
} from './projectDittoeTree';

describe('project DITTOE hierarchy', () => {
  it('nests pipelines beneath their authoritative orchestration', () => {
    const nodes = buildProjectDittoeTreeNodes([
      {
        id: 'group-1',
        project_id: 'project-1',
        name: 'Daily Load',
        created_at: '2026-08-04T00:00:00Z',
        updated_at: '2026-08-04T00:00:00Z',
        is_created_by_system: false,
        pipelineMetadataList: [{ id: 'pipeline-1', name: 'Customers' }],
      },
    ]);

    expect(nodes).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          id: 'orchestration:group-1',
          parentId: 'orchestrations',
        }),
        expect.objectContaining({
          id: 'orchestration-pipelines:group-1',
          parentId: 'orchestration:group-1',
        }),
        expect.objectContaining({
          id: 'pipeline:group-1:pipeline-1',
          parentId: 'orchestration-pipelines:group-1',
        }),
      ])
    );
  });

  it('round-trips typed deep-link node identifiers', () => {
    expect(parseOrchestrationNodeId(orchestrationNodeId('group-1'))).toBe(
      'group-1'
    );
    expect(
      parsePipelineNodeId(pipelineNodeId('group-1', 'pipeline-1'))
    ).toEqual({ orchestrationId: 'group-1', pipelineId: 'pipeline-1' });
  });
});
