import type { FoundryEndpoint } from '../hooks/useFoundryConsole';
import {
  foundryArtifactLabel,
  sortFoundryArtifactsNewestFirst,
  type FoundryArtifactSummary,
} from './projectFoundryArtifacts';
import type {
  ProjectFoundryArtifactNodeId,
  ProjectFoundryEndpointNodeId,
  ProjectWorkspaceNode,
  ProjectWorkspaceNodeId,
} from './types';

export const foundryEndpointNodeId = (
  endpointId: string
): ProjectFoundryEndpointNodeId => `foundry-endpoint:${endpointId}`;

export const foundryArtifactNodeId = (
  artifactId: string
): ProjectFoundryArtifactNodeId => `foundry-artifact:${artifactId}`;

const parseNodeSuffix = (
  nodeId: ProjectWorkspaceNodeId,
  prefix: string
): string | null => {
  const value = nodeId.toString();
  return value.startsWith(prefix) && value.length > prefix.length
    ? value.slice(prefix.length)
    : null;
};

export const parseFoundryEndpointNodeId = (
  nodeId: ProjectWorkspaceNodeId
): string | null => parseNodeSuffix(nodeId, 'foundry-endpoint:');

export const parseFoundryArtifactNodeId = (
  nodeId: ProjectWorkspaceNodeId
): string | null => parseNodeSuffix(nodeId, 'foundry-artifact:');

export const buildProjectFoundryTreeNodes = (
  endpoints: FoundryEndpoint[],
  artifacts: FoundryArtifactSummary[]
): ProjectWorkspaceNode[] => [
  ...endpoints.map<ProjectWorkspaceNode>((endpoint) => ({
    id: foundryEndpointNodeId(endpoint.id),
    parentId: 'services',
    label: `${endpoint.http_method} ${endpoint.route_path}`,
    tabId: foundryEndpointNodeId(endpoint.id),
    available: true,
    disabled: false,
  })),
  ...sortFoundryArtifactsNewestFirst(artifacts).map<ProjectWorkspaceNode>(
    (artifact) => ({
      id: foundryArtifactNodeId(artifact.id),
      parentId: 'artifacts',
      label: foundryArtifactLabel(artifact),
      tabId: foundryArtifactNodeId(artifact.id),
      available: true,
      disabled: false,
    })
  ),
];
