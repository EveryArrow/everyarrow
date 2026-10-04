import { sendEvent, sendQuery } from '../hooks/useBackend';
import { unwrapArrayResponse } from '../utils/resourcePayload';
import { unwrapResponse } from '../utils/unwrapResponse';
import type { CreateProjectInput, PlatformProject } from './types';

export const PROJECT_SERVICES = {
  list: 'get_projects',
  get: 'get_project',
  create: 'create_project',
  update: 'update_project',
  archive: 'archive_project',
  resolveDefault: 'resolve_default_project',
} as const;

type ServiceErrorEnvelope = {
  status?: string;
  error?: string;
  message?: string;
};

const projectFromResponse = (response: unknown): PlatformProject => {
  const value = unwrapResponse(response);
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new Error('Project service returned an invalid response.');
  }
  const envelope = value as ServiceErrorEnvelope & Partial<PlatformProject>;
  if (envelope.status?.toLowerCase() === 'error' || envelope.error) {
    throw new Error(
      envelope.message || envelope.error || 'Project request failed.'
    );
  }
  if (!envelope.id || !envelope.name || !envelope.status) {
    throw new Error('Project service returned an incomplete project.');
  }
  return envelope as PlatformProject;
};

export const listProjects = async (
  includeArchived = false
): Promise<PlatformProject[]> => {
  const response = await sendQuery(null, {
    type: PROJECT_SERVICES.list,
    params: { include_archived: includeArchived },
  });
  return unwrapArrayResponse<PlatformProject>(response, ['projects']);
};

export const getProject = async (projectId: string): Promise<PlatformProject> =>
  projectFromResponse(
    await sendQuery(null, {
      type: PROJECT_SERVICES.get,
      params: { id: projectId, project_id: projectId },
    })
  );

export const createProject = async (
  input: CreateProjectInput
): Promise<PlatformProject> =>
  projectFromResponse(
    await sendEvent(new AbortController(), {
      type: PROJECT_SERVICES.create,
      params: {
        name: input.name.trim(),
        ...(input.description?.trim()
          ? { description: input.description.trim() }
          : {}),
      },
    })
  );

export const archiveProject = async (
  projectId: string
): Promise<PlatformProject> =>
  projectFromResponse(
    await sendEvent(new AbortController(), {
      type: PROJECT_SERVICES.archive,
      params: { id: projectId },
    })
  );

export const updateProjectName = async (projectId: string, input: {
  name: string; preview?: boolean; confirmed?: boolean; expected_name?: string; expected_route_changes?: unknown[];
}): Promise<Pick<PlatformProject, 'id' | 'name'> & { old_name?: string; route_changes?: unknown[] }> => projectFromResponse(await sendEvent(new AbortController(), {
  type: PROJECT_SERVICES.update, params: { ...input, id: projectId, project_id: projectId },
}));

export const resolveDefaultProject = async (): Promise<PlatformProject> =>
  projectFromResponse(
    await sendQuery(null, {
      type: PROJECT_SERVICES.resolveDefault,
      params: {},
    })
  );
