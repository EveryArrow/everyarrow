export type ProjectStatus = 'ACTIVE' | 'ARCHIVED';

export interface PlatformProject {
  id: string;
  customer_id: string;
  name: string;
  description?: string | null;
  status: ProjectStatus;
  is_default: boolean;
  created_at: string;
  updated_at: string;
  archived_at?: string | null;
  archived_by_principal_id?: string | null;
}

export interface CreateProjectInput {
  name: string;
  description?: string;
}

export type ProjectWorkspaceStaticNodeId =
  | 'overview'
  | 'connections'
  | 'dittoe'
  | 'orchestrations'
  | 'pipelines'
  | 'foundry'
  | 'services'
  | 'deployments'
  | 'artifacts'
  | 'operations'
  | 'runs'
  | 'logs'
  | 'metrics'
  | 'access'
  | 'code';

export type ProjectOrchestrationNodeId = `orchestration:${string}`;
export type ProjectOrchestrationPipelinesNodeId =
  `orchestration-pipelines:${string}`;
export type ProjectPipelineNodeId = `pipeline:${string}:${string}`;
export type ProjectFoundryEndpointNodeId = `foundry-endpoint:${string}`;
export type ProjectFoundryArtifactNodeId = `foundry-artifact:${string}`;

export type ProjectWorkspaceNodeId =
  | ProjectWorkspaceStaticNodeId
  | ProjectOrchestrationNodeId
  | ProjectOrchestrationPipelinesNodeId
  | ProjectPipelineNodeId
  | ProjectFoundryEndpointNodeId
  | ProjectFoundryArtifactNodeId;

export type ProjectWorkspaceCapabilities = Record<
  ProjectWorkspaceStaticNodeId,
  boolean
>;

export interface ProjectWorkspaceNode {
  id: ProjectWorkspaceNodeId;
  parentId?: ProjectWorkspaceNodeId;
  label: string;
  available: boolean;
  disabled: boolean;
  expanded?: boolean;
  tabId?: ProjectWorkspaceNodeId;
}

export interface ProjectWorkspaceUrlState {
  selectedNodeId: ProjectWorkspaceNodeId;
  openTabIds: ProjectWorkspaceNodeId[];
  activeTabId: ProjectWorkspaceNodeId;
}

export interface ProjectWorkspaceTab {
  id: ProjectWorkspaceNodeId;
  label: string;
}
