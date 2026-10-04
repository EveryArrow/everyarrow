import type { Server } from '../models/everyarrow/Server';
import type { Resource } from '../models/everyarrow/Resource';
import type { Field } from '../models/everyarrow/Field';
import { unwrapResourceList, unwrapResourceFieldList } from '../utils/resourcePayload';
import useSWR, { type ScopedMutator } from 'swr';
import { toast } from 'sonner';
import {
  axiosClient,
  sendQuery,
  usesLocalServiceProxy,
} from './useBackend';
import {
  getOptionalRuntimeConfig,
  getRuntimeConfig,
} from '../config/runtimeConfig';
import keycloak from '../utils/keycloak-auth';
import { unwrapResponse } from '../utils/unwrapResponse';
import { unwrapArrayResponse } from '../utils/resourcePayload';
import { mapBackendRequestError } from './backendRequestErrors';
import {
  foundryArtifactDetailParams,
  foundryArtifactListParams,
  type FoundryArtifactDetail,
  type FoundryArtifactSummary,
} from '../projects/projectFoundryArtifacts';
import {
  foundryProjectDetailParams,
  foundryProjectListParams,
  foundryProjectMutationParams,
} from '../projects/foundryProjectScope';
import {
  foundryAuthorizationHeaders,
  foundryPrincipalResolutionParams,
} from './foundryRequestAuth';

function unwrap(res: unknown): unknown {
  return unwrapResponse(res);
}

export const API_BUILDER_SERVICES = {
  resolvePrincipal: 'resolve_principal',
  getServerResources: 'get_server_resources',
  getResourceFields: 'get_resource_fields',
  listProjects: 'get_foundry_projects',
  getProject: 'get_foundry_project',
  getProjectEndpoints: 'get_foundry_project_endpoints',
  getProjectEndpoint: 'get_foundry_project_endpoint',
  getProjectArtifacts: 'get_foundry_project_artifacts',
  getProjectArtifact: 'get_foundry_project_artifact',
  getPostmanCollection: 'get_foundry_postman_collection',
  createProject: 'create_foundry_project',
  generateApi: 'generate_foundry_api',
  renameSurface: 'rename_foundry_surface',
  updateProjectEndpoint: 'update_foundry_project_endpoint',
  deleteProject: 'delete_foundry_project',
  deleteSurface: 'delete_foundry_surface',
} as const;

type ApiBuilderService =
  (typeof API_BUILDER_SERVICES)[keyof typeof API_BUILDER_SERVICES];

interface ApiBuilderServicePayload {
  type: ApiBuilderService;
  params?: Record<string, unknown>;
}

function apiBuilderPayload(
  type: unknown,
  params: unknown
): ApiBuilderServicePayload {
  if (
    typeof type !== 'string' ||
    !Object.values(API_BUILDER_SERVICES).includes(type as ApiBuilderService)
  ) {
    throw new Error('Foundry request is missing a supported service type.');
  }
  return {
    type: type as ApiBuilderService,
    params:
      params && typeof params === 'object' && !Array.isArray(params)
        ? (params as Record<string, unknown>)
        : {},
  };
}

type ApiBuilderServiceKey = [ApiBuilderService, Record<string, unknown>];

function apiBuilderServiceKey(
  type: ApiBuilderService,
  params: Record<string, unknown> = {}
): ApiBuilderServiceKey {
  return [type, params];
}

function successfulFoundryResponse(error: unknown) {
  if (!error || typeof error !== 'object' || !('response' in error)) {
    return null;
  }

  const response = (error as { response?: { data?: unknown } }).response;
  const data = response?.data;
  if (
    data &&
    typeof data === 'object' &&
    !Array.isArray(data) &&
    (data as Record<string, unknown>).success === true
  ) {
    return data;
  }

  return null;
}

let cachedCustomerId: string | null = null;

function getFoundryPath(requestKind: 'query' | 'event') {
  if (requestKind === 'query') {
    return (
      getOptionalRuntimeConfig('VITE_FOUNDRY_QUERY_PATH') || '/foundry/query'
    );
  }

  return (
    getOptionalRuntimeConfig('VITE_FOUNDRY_EVENT_PATH') || '/foundry/event'
  );
}

async function resolveFoundryCustomerId(): Promise<string> {
  if (cachedCustomerId) {
    return cachedCustomerId;
  }

  const params = foundryPrincipalResolutionParams(
    keycloak.tokenParsed as Record<string, unknown> | undefined,
    usesLocalServiceProxy()
  );

  try {
    const response = await sendQuery(null, {
      type: API_BUILDER_SERVICES.resolvePrincipal,
      params,
    });
    const result = unwrap(response);
    const resultRecord =
      result && typeof result === 'object' && !Array.isArray(result)
        ? (result as Record<string, unknown>)
        : null;
    const customerId =
      typeof resultRecord?.value === 'string'
        ? resultRecord.value
        : typeof resultRecord?.customer_id === 'string'
          ? resultRecord.customer_id
          : null;

    if (customerId) {
      cachedCustomerId = customerId;
      return customerId;
    }
  } catch (error) {
    console.warn(
      'Failed to resolve API Builder customer id from Security.',
      error
    );
  }

  throw new Error(
    'API Builder customer mapping is missing for the signed-in user.'
  );
}

async function sendFoundryRequest(
  requestKind: 'query' | 'event',
  payload: ApiBuilderServicePayload
) {
  const localServiceProxy = usesLocalServiceProxy();
  if (!localServiceProxy) {
    try {
      await keycloak.updateToken(120);
    } catch (error) {
      console.error('Failed to refresh API Builder token:', error);
    }
  }

  const headers = foundryAuthorizationHeaders(
    localServiceProxy,
    keycloak.token
  );
  const path = getFoundryPath(requestKind);

  try {
    const response = await axiosClient.post(
      path,
      {
        ...(payload || {}),
        params: {
          ...(payload?.params || {}),
          console_id: getRuntimeConfig('VITE_CONSOLE_ID'),
        },
      },
      headers ? { headers } : {}
    );

    const data = response?.data ?? response;
    const topLevelMessage =
      typeof data?.message === 'string' ? data.message : null;
    const bodyMessage =
      typeof data?.body?.message === 'string' ? data.body.message : null;
    const errorMessage = bodyMessage || topLevelMessage;
    const failed =
      data?.success === false ||
      data?.body?.success === false ||
      data?.status === 'error' ||
      data?.body?.status === 'error' ||
      data?.error ||
      data?.body?.error;

    if (failed) {
      throw new Error(errorMessage || 'API Builder request failed.');
    }

    return data;
  } catch (error) {
    // Event Manager currently derives the HTTP status from a project's
    // domain-level `status: "error"` field. The Foundry query itself still
    // succeeded and returned the project, so allow the UI to render its
    // persisted status_detail instead of discarding it as an HTTP failure.
    const successfulResponse = successfulFoundryResponse(error);
    if (successfulResponse) {
      return successfulResponse;
    }
    throw mapBackendRequestError(error);
  }
}

function sendFoundryQuery(payload: ApiBuilderServicePayload) {
  return sendFoundryRequest('query', payload);
}

function sendFoundryEvent(payload: ApiBuilderServicePayload) {
  return sendFoundryRequest('event', payload);
}

function useResolvedCustomerId() {
  return useSWR('console-foundry-customer-id', resolveFoundryCustomerId, {
    revalidateOnFocus: false,
    revalidateOnReconnect: false,
    onError: (error: Error) => toast.error(error.message),
  });
}

export interface FoundryProjectSummary {
  surface_id?: string;
  surface_name?: string;
  description?: string;
  id: string;
  name: string;
  model_id?: string | null;
  model_name?: string | null;
  source_kind?: 'connection' | 'model' | null;
  status: string;
  status_detail: string | null;
  schema_name: string | null;
  selected_tables: string[];
  server_name: string | null;
  server_type: string | null;
  endpoint_count: number;
  created_at: string;
  updated_at: string;
}

export interface FoundryProjectDetail extends FoundryProjectSummary {
  customer_server_id?: number | null;
  dialect?: string | null;
}

export interface FoundrySurfaceSummary extends Omit<FoundryProjectSummary, 'id' | 'name'> {
  customer_server_id?: number;
  surface_id: string;
  surface_name: string;
  description?: string;
  project_id: string;
}

export interface FoundryProjectOverview {
  id: string;
  name: string;
  status: string;
  endpoint_count: number;
  created_at: string;
  updated_at: string;
  surfaces: FoundrySurfaceSummary[];
}

export interface FoundryEndpoint {
  id: string;
  service_type: string;
  http_method: string;
  route_path: string;
  db_function: string;
  schema_name: string;
  description: string;
}

export interface FoundryEndpointDetail extends FoundryEndpoint {
  surface_id: string;
  project_id: string;
  project_name: string;
  authentication_required: true;
  request_schema?: Record<string, unknown> | null;
  function: {
    oid: string;
    arguments: string;
    result: string;
    definition: string;
  };
}

export interface FoundryPostmanCollection {
  item?: unknown[];
  variable?: Array<{ key?: string; value?: string }>;
  [key: string]: unknown;
}

function isFoundryProjectDetail(value: unknown): value is FoundryProjectDetail {
  if (!value || typeof value !== 'object') {
    return false;
  }

  const candidate = value as Partial<FoundryProjectDetail>;
  return (
    typeof candidate.id === 'string' && Array.isArray(candidate.selected_tables)
  );
}

export function useFoundryProjects(projectId?: string) {
  const {
    data: customerId,
    error: customerError,
    isLoading: isCustomerLoading,
  } = useResolvedCustomerId();

  const projects = useSWR<FoundryProjectOverview[]>(
    customerId
      ? apiBuilderServiceKey(API_BUILDER_SERVICES.listProjects, {
          ...foundryProjectListParams(customerId, projectId),
        })
      : null,
    ([type, params]) =>
      sendFoundryQuery(apiBuilderPayload(type, params)).then((res) =>
        unwrapArrayResponse<FoundryProjectOverview>(res, [
          'projects',
          'foundry_projects',
        ])
      ),
    {
      revalidateOnFocus: false,
      refreshInterval: (data) => {
        const items = Array.isArray(data) ? data : [];
        return items.some(
          (project) =>
            project.surfaces.some(surface => surface.status === 'generating' || surface.status === 'created')
        )
          ? 3000
          : 0;
      },
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );

  return {
    ...projects,
    error: customerError ?? projects.error,
    isLoading: (!customerId && isCustomerLoading) || projects.isLoading,
  };
}

export function useFoundryProject(projectId: string | undefined, surfaceId?: string) {
  const {
    data: customerId,
    error: customerError,
    isLoading: isCustomerLoading,
  } = useResolvedCustomerId();

  const project = useSWR<FoundryProjectDetail>(
    projectId && surfaceId && customerId
      ? apiBuilderServiceKey(API_BUILDER_SERVICES.getProject, {
          ...foundryProjectDetailParams(projectId, customerId),
          surface_id: surfaceId,
        })
      : null,
    ([type, params]) =>
      sendFoundryQuery(apiBuilderPayload(type, params)).then((res) => {
        const data = unwrap(res);
        if (isFoundryProjectDetail(data)) {
          return data;
        }

        const message =
          data &&
          typeof data === 'object' &&
          'message' in data &&
          typeof data.message === 'string'
            ? data.message
            : 'Failed to load project';
        throw new Error(message);
      }),
    {
      revalidateOnFocus: false,
      refreshInterval: (data) => {
        const status = (data as FoundryProjectDetail | undefined)?.status;
        return status === 'generating' || status === 'created' ? 3000 : 0;
      },
      onError: (error: Error) => toast.error(error.message),
    }
  );

  return {
    ...project,
    error: customerError ?? project.error,
    isLoading: (!customerId && isCustomerLoading) || project.isLoading,
  };
}

export function useFoundryProjectEndpoints(
  projectId: string | undefined,
  isGenerating = false,
  surfaceId?: string
) {
  const {
    data: customerId,
    error: customerError,
    isLoading: isCustomerLoading,
  } = useResolvedCustomerId();

  const endpoints = useSWR<FoundryEndpoint[]>(
    projectId && surfaceId && customerId
      ? apiBuilderServiceKey(API_BUILDER_SERVICES.getProjectEndpoints, {
          project_id: projectId,
          surface_id: surfaceId,
          customer_id: customerId,
        })
      : null,
    ([type, params]) =>
      sendFoundryQuery(apiBuilderPayload(type, params)).then((res) =>
        unwrapArrayResponse<FoundryEndpoint>(res, [
          'endpoints',
          'project_endpoints',
        ])
      ),
    {
      revalidateOnFocus: false,
      refreshInterval: isGenerating ? 3000 : 0,
      onError: (error: Error) => toast.error(error.message),
    }
  );

  return {
    ...endpoints,
    error: customerError ?? endpoints.error,
    isLoading: (!customerId && isCustomerLoading) || endpoints.isLoading,
  };
}

export function useFoundryProjectEndpoint(
  projectId: string | undefined,
  endpointId: string | undefined
) {
  const {
    data: customerId,
    error: customerError,
    isLoading: isCustomerLoading,
  } = useResolvedCustomerId();

  const endpoint = useSWR<FoundryEndpointDetail>(
    projectId && endpointId && customerId
      ? apiBuilderServiceKey(API_BUILDER_SERVICES.getProjectEndpoint, {
          project_id: projectId,
          endpoint_id: endpointId,
          customer_id: customerId,
        })
      : null,
    ([type, params]) =>
      sendFoundryQuery(apiBuilderPayload(type, params)).then(
        (res) => unwrap(res) as FoundryEndpointDetail
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );

  return {
    ...endpoint,
    error: customerError ?? endpoint.error,
    isLoading: (!customerId && isCustomerLoading) || endpoint.isLoading,
  };
}

export function useFoundryProjectArtifacts(
  projectId: string | undefined,
  isGenerating = false,
  surfaceId?: string
) {
  const {
    data: customerId,
    error: customerError,
    isLoading: isCustomerLoading,
  } = useResolvedCustomerId();

  const artifacts = useSWR<FoundryArtifactSummary[]>(
    projectId && surfaceId && customerId
      ? apiBuilderServiceKey(
          API_BUILDER_SERVICES.getProjectArtifacts,
          foundryArtifactListParams(projectId, customerId, surfaceId)
        )
      : null,
    ([type, params]) =>
      sendFoundryQuery(apiBuilderPayload(type, params)).then((res) =>
        unwrapArrayResponse<FoundryArtifactSummary>(res, [
          'artifacts',
          'project_artifacts',
        ])
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      refreshInterval: isGenerating ? 3000 : 0,
      onError: (error: Error) => toast.error(error.message),
    }
  );

  return {
    ...artifacts,
    error: customerError ?? artifacts.error,
    isLoading: (!customerId && isCustomerLoading) || artifacts.isLoading,
  };
}

export function useFoundryProjectArtifact(
  projectId: string | undefined,
  artifactId: string | undefined,
  surfaceId?: string
) {
  const {
    data: customerId,
    error: customerError,
    isLoading: isCustomerLoading,
  } = useResolvedCustomerId();

  const artifact = useSWR<FoundryArtifactDetail>(
    projectId && artifactId && surfaceId && customerId
      ? apiBuilderServiceKey(
          API_BUILDER_SERVICES.getProjectArtifact,
          foundryArtifactDetailParams(projectId, customerId, artifactId, surfaceId)
        )
      : null,
    ([type, params]) =>
      sendFoundryQuery(apiBuilderPayload(type, params)).then((res) => {
        const value = unwrap(res);
        if (!value || typeof value !== 'object' || Array.isArray(value)) {
          throw new Error(
            'Foundry artifact service returned an invalid response.'
          );
        }
        return value as FoundryArtifactDetail;
      }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );

  return {
    ...artifact,
    error: customerError ?? artifact.error,
    isLoading: (!customerId && isCustomerLoading) || artifact.isLoading,
  };
}

export function useFoundryPostmanCollection(
  projectId: string | undefined,
  isGenerating = false,
  surfaceId?: string
) {
  const {
    data: customerId,
    error: customerError,
    isLoading: isCustomerLoading,
  } = useResolvedCustomerId();

  const collection = useSWR<FoundryPostmanCollection>(
    projectId && surfaceId && customerId
      ? apiBuilderServiceKey(API_BUILDER_SERVICES.getPostmanCollection, {
          project_id: projectId,
          surface_id: surfaceId,
          customer_id: customerId,
        })
      : null,
    ([type, params]) =>
      sendFoundryQuery(apiBuilderPayload(type, params)).then(
        (res) => unwrap(res) as FoundryPostmanCollection
      ),
    {
      revalidateOnFocus: false,
      refreshInterval: isGenerating ? 3000 : 0,
      onError: (error: Error) => toast.error(error.message),
    }
  );

  return {
    ...collection,
    error: customerError ?? collection.error,
    isLoading: (!customerId && isCustomerLoading) || collection.isLoading,
  };
}

export async function createFoundryProject(params: {
  surface_name: string;
  project_id?: string;
  project_name: string;
  customer_server_id?: number;
  model_id?: string;
  schema?: string;
  description?: string;
  selected_tables?: string[];
  table_functions?: Record<string, import('../components/TemplatePages/everyarrow/Foundry/softDeleteConfiguration').TableFunctions>;
}) {
  const customerId = await resolveFoundryCustomerId();
  const res = await sendFoundryEvent({
    type: API_BUILDER_SERVICES.createProject,
    params: { ...params, customer_id: customerId },
  });
  return unwrap(res);
}

export async function generateFoundryApi(projectId: string, surfaceId: string | undefined) {
  if (!surfaceId) throw new Error('Select an API surface before generating.');
  const customerId = await resolveFoundryCustomerId();
  const res = await sendFoundryEvent({
    type: API_BUILDER_SERVICES.generateApi,
    params: { project_id: projectId, surface_id: surfaceId, customer_id: customerId },
  });
  return unwrap(res);
}

export async function renameFoundrySurface(params: {
  project_id: string; surface_id: string; name: string; description?: string; preview?: boolean;
  confirmed?: boolean; expected_name?: string; expected_route_changes?: unknown[];
}) {
  const customerId = await resolveFoundryCustomerId();
  return unwrap(await sendFoundryEvent({ type: API_BUILDER_SERVICES.renameSurface, params: { ...params, customer_id: customerId } }));
}

export async function updateFoundryProjectEndpoint(params: {
  project_id: string;
  endpoint_id: string;
  http_method: string;
  route_path: string;
  description: string;
}) {
  const customerId = await resolveFoundryCustomerId();
  const res = await sendFoundryEvent({
    type: API_BUILDER_SERVICES.updateProjectEndpoint,
    params: { ...params, customer_id: customerId },
  });
  return unwrap(res);
}

export async function deleteFoundryProject(projectId: string) {
  const customerId = await resolveFoundryCustomerId();
  const res = await sendFoundryEvent({
    type: API_BUILDER_SERVICES.deleteProject,
    params: {
      id: projectId,
      ...foundryProjectMutationParams(projectId, customerId),
    },
  });
  return unwrap(res);
}

export function useFoundryServerResources(server: Server | null, customerServerId?: number | null) {
  const customer = useResolvedCustomerId();
  const resources = useSWR<Resource[]>(
    server && customer.data
      ? apiBuilderServiceKey(API_BUILDER_SERVICES.getServerResources, {
          customer_id: customer.data,
          ...(customerServerId ? { customer_server_id: customerServerId } : { server }),
        })
      : null,
    ([type, params]) => sendFoundryQuery(apiBuilderPayload(type, params)).then(unwrapResourceList),
    { revalidateOnFocus: false, revalidateOnReconnect: false, onError: (error: Error) => toast.error(error.message) }
  );
  return { ...resources, error: customer.error ?? resources.error,
    isLoading: (!customer.data && customer.isLoading) || resources.isLoading };
}

export function useFoundryResourceFields(resource: Resource | null, server: Server | null,
  customerServerId?: number | null) {
  const customer = useResolvedCustomerId();
  const fields = useSWR<Field[]>(
    resource && server && customer.data
      ? apiBuilderServiceKey(API_BUILDER_SERVICES.getResourceFields, {
          customer_id: customer.data,
          resource: customerServerId ? { ...resource, server: undefined } : resource,
          ...(customerServerId ? { customer_server_id: customerServerId } : { server }),
        })
      : null,
    ([type, params]) => sendFoundryQuery(apiBuilderPayload(type, params)).then(unwrapResourceFieldList),
    { revalidateOnFocus: false, revalidateOnReconnect: false, onError: (error: Error) => toast.error(error.message) }
  );
  return { ...fields, error: customer.error ?? fields.error,
    isLoading: (!customer.data && customer.isLoading) || fields.isLoading };
}

export async function deleteFoundrySurface(projectId: string, surfaceId: string, mutate: ScopedMutator) {
  if (!projectId || !surfaceId) throw new Error('Select an API surface to delete.');
  const customerId = await resolveFoundryCustomerId();
  const result = unwrap(await sendFoundryEvent({ type: API_BUILDER_SERVICES.deleteSurface,
    params: { project_id: projectId, surface_id: surfaceId, customer_id: customerId } }));
  await mutate(key => Array.isArray(key) && key[0] === API_BUILDER_SERVICES.getServerResources, undefined, { revalidate: true });
  return result;
}
