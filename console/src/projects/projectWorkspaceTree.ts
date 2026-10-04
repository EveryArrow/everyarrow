import type {
  ProjectWorkspaceCapabilities,
  ProjectWorkspaceNode,
  ProjectWorkspaceNodeId,
  ProjectWorkspaceStaticNodeId,
} from './types';

export const DEFAULT_PROJECT_WORKSPACE_CAPABILITIES: ProjectWorkspaceCapabilities =
  {
    overview: true,
    connections: false,
    dittoe: false,
    orchestrations: false,
    pipelines: false,
    foundry: false,
    services: false,
    deployments: false,
    artifacts: false,
    operations: false,
    runs: false,
    logs: false,
    metrics: false,
    access: false,
    code: false,
  };

type NodeDefinition = {
  id: ProjectWorkspaceStaticNodeId;
  parentId?: ProjectWorkspaceStaticNodeId;
  label: string;
  tabId?: ProjectWorkspaceStaticNodeId;
};

const NODE_DEFINITIONS: NodeDefinition[] = [
  { id: 'overview', label: 'Overview', tabId: 'overview' },
  { id: 'connections', label: 'Connections', tabId: 'connections' },
  { id: 'dittoe', label: 'DITTOE' },
  {
    id: 'orchestrations',
    parentId: 'dittoe',
    label: 'Orchestrations',
    tabId: 'orchestrations',
  },
  {
    id: 'pipelines',
    parentId: 'dittoe',
    label: 'Pipelines',
    tabId: 'pipelines',
  },
  { id: 'foundry', label: 'Foundry' },
  {
    id: 'services',
    parentId: 'foundry',
    label: 'Services / Endpoints',
    tabId: 'services',
  },
  { id: 'deployments', label: 'Deployments' },
  {
    id: 'artifacts',
    parentId: 'deployments',
    label: 'Artifacts',
    tabId: 'artifacts',
  },
  { id: 'operations', label: 'Operations' },
  {
    id: 'runs',
    parentId: 'operations',
    label: 'Runs',
    tabId: 'runs',
  },
  {
    id: 'logs',
    parentId: 'operations',
    label: 'Logs',
    tabId: 'logs',
  },
  {
    id: 'metrics',
    parentId: 'operations',
    label: 'Metrics',
    tabId: 'metrics',
  },
  {
    id: 'access',
    parentId: 'operations',
    label: 'Access',
    tabId: 'access',
  },
  { id: 'code', label: 'Code', tabId: 'code' },
];

export const buildProjectWorkspaceTree = (
  capabilities: ProjectWorkspaceCapabilities
): ProjectWorkspaceNode[] => {
  const visibleDefinitions = NODE_DEFINITIONS.filter(
    (definition) => definition.id !== 'code' || capabilities.code
  );

  return visibleDefinitions.map((definition) => {
    const available = definition.tabId ? capabilities[definition.id] : true;
    return {
      ...definition,
      available,
      disabled: !available,
      ...(!definition.tabId ? { expanded: true } : {}),
    };
  });
};

export const availableProjectNodeIds = (
  nodes: ProjectWorkspaceNode[]
): Set<ProjectWorkspaceNodeId> =>
  new Set(
    nodes.filter((node) => node.available && node.tabId).map((node) => node.id)
  );

export const projectNodeLabel = (
  nodeId: ProjectWorkspaceNodeId,
  nodes: ProjectWorkspaceNode[]
): string => nodes.find((node) => node.id === nodeId)?.label || 'Project';
