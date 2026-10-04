import type { ProjectWorkspaceNodeId, ProjectWorkspaceUrlState } from './types';

export const DEFAULT_PROJECT_NODE_ID: ProjectWorkspaceNodeId = 'overview';

const parseNode = (
  value: string | null,
  availableNodeIds: Set<ProjectWorkspaceNodeId>
): ProjectWorkspaceNodeId =>
  value && availableNodeIds.has(value as ProjectWorkspaceNodeId)
    ? (value as ProjectWorkspaceNodeId)
    : DEFAULT_PROJECT_NODE_ID;

export const parseProjectWorkspaceState = (
  search: string,
  availableNodeIds: Set<ProjectWorkspaceNodeId>
): ProjectWorkspaceUrlState => {
  const params = new URLSearchParams(search);
  const selectedNodeId = parseNode(params.get('node'), availableNodeIds);
  const requestedTabs = (params.get('tabs') || '')
    .split(',')
    .map((value) => value.trim())
    .filter((value): value is ProjectWorkspaceNodeId =>
      availableNodeIds.has(value as ProjectWorkspaceNodeId)
    );
  const openTabIds = Array.from(
    new Set<ProjectWorkspaceNodeId>([DEFAULT_PROJECT_NODE_ID, ...requestedTabs])
  );
  const requestedActiveTab = parseNode(
    params.get('active_tab'),
    availableNodeIds
  );
  const activeTabId = openTabIds.includes(requestedActiveTab)
    ? requestedActiveTab
    : selectedNodeId;

  if (!openTabIds.includes(activeTabId)) {
    openTabIds.push(activeTabId);
  }

  return { selectedNodeId, openTabIds, activeTabId };
};

export const serializeProjectWorkspaceState = (
  state: ProjectWorkspaceUrlState,
  baseSearch = ''
): string => {
  const params = new URLSearchParams(baseSearch);
  params.set('node', state.selectedNodeId);
  params.set('tabs', Array.from(new Set(state.openTabIds)).join(','));
  params.set('active_tab', state.activeTabId);
  return params.toString();
};

export const focusProjectWorkspaceNode = (
  state: ProjectWorkspaceUrlState,
  nodeId: ProjectWorkspaceNodeId
): ProjectWorkspaceUrlState => ({
  selectedNodeId: nodeId,
  openTabIds: state.openTabIds.includes(nodeId)
    ? state.openTabIds
    : [...state.openTabIds, nodeId],
  activeTabId: nodeId,
});

export const focusProjectWorkspaceTab = (
  state: ProjectWorkspaceUrlState,
  tabId: ProjectWorkspaceNodeId
): ProjectWorkspaceUrlState => ({
  ...state,
  selectedNodeId: tabId,
  activeTabId: tabId,
});

export const selectProjectWorkspaceSurface = (
  state: ProjectWorkspaceUrlState,
  baseSearch: string,
  surfaceId: string
): string => {
  const params = new URLSearchParams(baseSearch);
  params.set('surface_id', surfaceId);
  const openTabIds = state.openTabIds.filter(
    (id) => !id.startsWith('foundry-endpoint:') && !id.startsWith('foundry-artifact:')
  );
  return serializeProjectWorkspaceState(
    focusProjectWorkspaceNode({ ...state, openTabIds }, 'services'),
    params.toString()
  );
};
