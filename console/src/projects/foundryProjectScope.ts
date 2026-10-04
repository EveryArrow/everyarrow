export type FoundryView = 'projects' | 'new' | 'detail' | 'endpoint';

export const createdFoundrySurface = (value: unknown) => {
  if (!value || typeof value !== 'object' || !('id' in value) || !('surface_id' in value)
    || typeof value.id !== 'string' || !value.id.trim()
    || typeof value.surface_id !== 'string' || !value.surface_id.trim()) {
    throw new Error('Surface creation did not return project and surface IDs.');
  }
  return { projectId: value.id, surfaceId: value.surface_id };
};

const normalizedProjectId = (projectId?: string | null) =>
  projectId?.trim() || undefined;

export const canonicalFoundryProjectId = (
  platformProjectId?: string | null,
  routeProjectId?: string | null
) =>
  normalizedProjectId(platformProjectId) || normalizedProjectId(routeProjectId);

export const foundryProjectListParams = (
  customerId: string,
  projectId?: string | null
): Record<string, string> => {
  const scopedProjectId = normalizedProjectId(projectId);
  return {
    customer_id: customerId,
    ...(scopedProjectId ? { project_id: scopedProjectId } : {}),
  };
};

export const foundryProjectDetailParams = (
  projectId: string,
  customerId: string
) => ({
  id: projectId,
  project_id: projectId,
  customer_id: customerId,
});

export const foundryProjectMutationParams = (
  projectId: string,
  customerId?: string
) => ({
  project_id: projectId,
  ...(customerId ? { customer_id: customerId } : {}),
});

export const isUnconfiguredFoundryProject = (status?: string | null) =>
  status?.trim().toLowerCase() === 'not_configured';

export const buildFoundrySearch = (
  view: FoundryView,
  projectId?: string | null,
  endpointId?: string | null,
  surfaceId?: string | null
) => {
  const params = new URLSearchParams();
  const canonicalProjectId = normalizedProjectId(projectId);

  if (view !== 'projects') {
    params.set('view', view);
  }
  if (canonicalProjectId) {
    params.set('project_id', canonicalProjectId);
    if (view === 'detail' || view === 'endpoint') {
      params.set('projectId', canonicalProjectId);
    }
  }
  if (view === 'endpoint' && endpointId) {
    params.set('endpointId', endpointId);
  }
  if ((view === 'detail' || view === 'endpoint') && surfaceId?.trim()) {
    params.set('surface_id', surfaceId.trim());
  }
  return params;
};
