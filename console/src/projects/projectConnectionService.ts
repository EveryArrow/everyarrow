import { sendEvent, sendQuery } from '../hooks/useBackend';
import { unwrapArrayResponse } from '../utils/resourcePayload';
import { unwrapResponse } from '../utils/unwrapResponse';
import { buildCopyReplacementPayload } from './projectConnectionCopy';
import type {
  CopyProjectConnectionInput,
  ProjectConnection,
} from './projectConnectionTypes';

export const PROJECT_CONNECTION_SERVICES = {
  list: 'get_project_connections',
  associate: 'associate_project_connection',
  dissociate: 'dissociate_project_connection',
  copy: 'copy_project_connection',
} as const;

const projectConnectionFromResponse = (
  response: unknown
): ProjectConnection => {
  const value = unwrapResponse(response);
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new Error('Project connection service returned an invalid response.');
  }
  const record = value as Record<string, unknown>;
  if (record.status === 'error' || typeof record.error === 'string') {
    throw new Error(
      (typeof record.message === 'string' && record.message) ||
        (typeof record.error === 'string' && record.error) ||
        'Project connection request failed.'
    );
  }
  if (!record.id || !record.project_id || !record.customer_server_id) {
    throw new Error(
      'Project connection service returned an incomplete response.'
    );
  }
  return record as unknown as ProjectConnection;
};

export const listProjectConnections = async (
  projectId: string
): Promise<ProjectConnection[]> => {
  const response = await sendQuery(null, {
    type: PROJECT_CONNECTION_SERVICES.list,
    params: { project_id: projectId },
  });
  return unwrapArrayResponse<ProjectConnection>(response, [
    'project_connections',
    'connections',
  ]);
};

export const associateProjectConnection = async (
  projectId: string,
  customerServerId: number
): Promise<ProjectConnection> =>
  projectConnectionFromResponse(
    await sendEvent(new AbortController(), {
      type: PROJECT_CONNECTION_SERVICES.associate,
      params: {
        project_id: projectId,
        customer_server_id: customerServerId,
      },
    })
  );

export const dissociateProjectConnection = async (
  associationId: string
): Promise<ProjectConnection> =>
  projectConnectionFromResponse(
    await sendEvent(new AbortController(), {
      type: PROJECT_CONNECTION_SERVICES.dissociate,
      params: { id: associationId },
    })
  );

export const copyProjectConnection = async (
  input: CopyProjectConnectionInput
): Promise<ProjectConnection> => {
  const replacementProperties = buildCopyReplacementPayload(
    input.allowedReplacementFields,
    input.replacementProperties
  );
  return projectConnectionFromResponse(
    await sendEvent(new AbortController(), {
      type: PROJECT_CONNECTION_SERVICES.copy,
      params: {
        project_id: input.projectId,
        source_customer_server_id: input.sourceCustomerServerId,
        name: input.name.trim(),
        replacement_properties: replacementProperties,
      },
    })
  );
};
