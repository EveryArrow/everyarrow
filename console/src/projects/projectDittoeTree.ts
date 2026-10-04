import type { ProjectOrchestration } from './projectDittoeTypes';
import type {
  ProjectOrchestrationNodeId,
  ProjectOrchestrationPipelinesNodeId,
  ProjectPipelineNodeId,
  ProjectWorkspaceNode,
  ProjectWorkspaceNodeId,
} from './types';

export const orchestrationNodeId = (
  orchestrationId: string
): ProjectOrchestrationNodeId => `orchestration:${orchestrationId}`;

export const orchestrationPipelinesNodeId = (
  orchestrationId: string
): ProjectOrchestrationPipelinesNodeId =>
  `orchestration-pipelines:${orchestrationId}`;

export const pipelineNodeId = (
  orchestrationId: string,
  pipelineId: string
): ProjectPipelineNodeId => `pipeline:${orchestrationId}:${pipelineId}`;

export const parseOrchestrationNodeId = (
  nodeId: ProjectWorkspaceNodeId
): string | null =>
  nodeId.startsWith('orchestration:')
    ? nodeId.slice('orchestration:'.length)
    : null;

export const parsePipelineNodeId = (
  nodeId: ProjectWorkspaceNodeId
): { orchestrationId: string; pipelineId: string } | null => {
  if (!nodeId.startsWith('pipeline:')) return null;
  const [, orchestrationId, pipelineId] = nodeId.split(':');
  return orchestrationId && pipelineId ? { orchestrationId, pipelineId } : null;
};

export const buildProjectDittoeTreeNodes = (
  orchestrations: ProjectOrchestration[]
): ProjectWorkspaceNode[] =>
  orchestrations.flatMap((orchestration) => {
    const orchestrationId = orchestrationNodeId(orchestration.id);
    const pipelinesId = orchestrationPipelinesNodeId(orchestration.id);
    const pipelineNodes = (orchestration.pipelineMetadataList || []).map(
      (pipeline) => ({
        id: pipelineNodeId(orchestration.id, pipeline.id),
        parentId: pipelinesId,
        label: pipeline.name || pipeline.id,
        available: true,
        disabled: false,
        tabId: pipelineNodeId(orchestration.id, pipeline.id),
      })
    );
    return [
      {
        id: orchestrationId,
        parentId: 'orchestrations',
        label: orchestration.name || orchestration.id,
        available: true,
        disabled: false,
        expanded: true,
        tabId: orchestrationId,
      },
      {
        id: pipelinesId,
        parentId: orchestrationId,
        label: 'Pipelines',
        available: true,
        disabled: false,
        expanded: true,
      },
      ...pipelineNodes,
    ];
  });
