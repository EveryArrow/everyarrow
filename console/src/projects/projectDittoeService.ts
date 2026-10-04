import { sendEvent, sendQuery } from '../hooks/useBackend';
import { unwrapArrayResponse } from '../utils/resourcePayload';
import { unwrapResponse } from '../utils/unwrapResponse';
import type {
  ProjectOrchestration,
  ProjectPipelineRecord,
  DittoeRunnerProvider,
  DittoeRunnerProviderOption,
  UpdateProjectOrchestrationInput,
  UpdateProjectPipelineInput,
} from './projectDittoeTypes';

export const PROJECT_DITTOE_SERVICES = {
  listOrchestrations: 'get_pipeline_metadata_groups',
  listPipelines: 'get_pipeline_metadatas',
  getPipeline: 'get_pipeline_metadata',
  createOrchestration: 'create_pipeline_metadata_group',
  updateOrchestration: 'update_pipeline_metadata_group',
  addMapping: 'add_pipeline_metadata_mapping',
  removeMapping: 'delete_pipeline_metadata_mapping',
  startOrchestration: 'start_pipeline_metadata_group',
  updatePipeline: 'update_pipeline_metadata',
  listRunnerProviders: 'get_dittoe_runner_providers',
} as const;

const requireSuccessfulResponse = (response: unknown): unknown => {
  const value = unwrapResponse(response);
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    return value;
  }
  const record = value as Record<string, unknown>;
  if (
    record.success === false ||
    record.status === 'error' ||
    typeof record.error === 'string'
  ) {
    throw new Error(
      (typeof record.message === 'string' && record.message) ||
        (typeof record.error === 'string' && record.error) ||
        'DITTOE project request failed.'
    );
  }
  return value;
};

export const listProjectOrchestrations = async (
  projectId: string
): Promise<ProjectOrchestration[]> =>
  unwrapArrayResponse<ProjectOrchestration>(
    await sendQuery(null, {
      type: PROJECT_DITTOE_SERVICES.listOrchestrations,
      params: {
        project_id: projectId,
        include_pipeline_metadata: 'names_only',
      },
    }),
    ['pipeline_metadata_groups', 'orchestrations', 'groups']
  );

export const listProjectPipelines = async (
  projectId: string
): Promise<ProjectPipelineRecord[]> =>
  unwrapArrayResponse<ProjectPipelineRecord>(
    await sendQuery(null, {
      type: PROJECT_DITTOE_SERVICES.listPipelines,
      params: { project_id: projectId, info_level: 'basic' },
    }),
    ['pipeline_metadatas', 'pipelines']
  );

export const getProjectPipeline = async (
  projectId: string,
  pipelineId: string
): Promise<ProjectPipelineRecord> => {
  const value = requireSuccessfulResponse(
    await sendQuery(null, {
      type: PROJECT_DITTOE_SERVICES.getPipeline,
      params: { project_id: projectId, id: pipelineId },
    })
  );
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new Error('Pipeline service returned an invalid response.');
  }
  return value as ProjectPipelineRecord;
};

export const createProjectOrchestration = async (
  projectId: string,
  params: Record<string, unknown>
) =>
  requireSuccessfulResponse(
    await sendEvent(null, {
      type: PROJECT_DITTOE_SERVICES.createOrchestration,
      params: { ...params, project_id: projectId },
    })
  );

export const updateProjectOrchestration = async (
  projectId: string,
  orchestrationId: string,
  input: UpdateProjectOrchestrationInput
) =>
  requireSuccessfulResponse(
    await sendEvent(null, {
      type: PROJECT_DITTOE_SERVICES.updateOrchestration,
      params: {
        project_id: projectId,
        id: orchestrationId,
        ...(input.name !== undefined ? { name: input.name.trim() } : {}),
        ...(input.description !== undefined
          ? { description: input.description.trim() }
          : {}),
      },
    })
  );

export const addProjectPipelineMapping = async (
  projectId: string,
  orchestrationId: string,
  pipelineId: string
) =>
  requireSuccessfulResponse(
    await sendEvent(null, {
      type: PROJECT_DITTOE_SERVICES.addMapping,
      params: {
        project_id: projectId,
        group_id: orchestrationId,
        id: pipelineId,
      },
    })
  );

export const removeProjectPipelineMapping = async (
  projectId: string,
  orchestrationId: string,
  pipelineId: string
) =>
  requireSuccessfulResponse(
    await sendEvent(null, {
      type: PROJECT_DITTOE_SERVICES.removeMapping,
      params: {
        project_id: projectId,
        group_id: orchestrationId,
        id: pipelineId,
      },
    })
  );

export const startProjectOrchestration = async (
  projectId: string,
  orchestrationId: string,
  runnerProvider?: DittoeRunnerProvider
) =>
  requireSuccessfulResponse(
    await sendEvent(null, {
      type: PROJECT_DITTOE_SERVICES.startOrchestration,
      params: {
        project_id: projectId,
        pipelineMetadataGroupId: orchestrationId,
        ...(runnerProvider ? { runner_provider: runnerProvider } : {}),
      },
    })
  );

export const startDittoeOrchestration = async (
  orchestrationId: string,
  runnerProvider: DittoeRunnerProvider,
  projectId?: string
) =>
  requireSuccessfulResponse(
    await sendEvent(null, {
      type: PROJECT_DITTOE_SERVICES.startOrchestration,
      params: {
        ...(projectId ? { project_id: projectId } : {}),
        pipelineMetadataGroupId: orchestrationId,
        runner_provider: runnerProvider,
      },
    })
  );

export const listDittoeRunnerProviders = async (): Promise<
  DittoeRunnerProviderOption[]
> =>
  unwrapArrayResponse<DittoeRunnerProviderOption>(
    await sendQuery(null, {
      type: PROJECT_DITTOE_SERVICES.listRunnerProviders,
      params: {},
    }),
    ['providers']
  ).filter((provider) => provider.available);

export const selectInitialDittoeRunnerProvider = (
  providers: DittoeRunnerProviderOption[]
): DittoeRunnerProvider | null => {
  const availableProviders = providers.filter((provider) => provider.available);
  const defaultProvider = availableProviders.find(
    (provider) => provider.default
  );
  return (
    defaultProvider?.provider ??
    (availableProviders.length === 1 ? availableProviders[0].provider : null)
  );
};

export const updateProjectPipeline = async (
  projectId: string,
  pipelineId: string,
  input: UpdateProjectPipelineInput
) =>
  requireSuccessfulResponse(
    await sendEvent(null, {
      type: PROJECT_DITTOE_SERVICES.updatePipeline,
      params: {
        project_id: projectId,
        id: pipelineId,
        pipeline_metadata: input.pipelineMetadata,
        source_server_id: input.sourceServerId,
        target_server_id: input.targetServerId,
      },
    })
  );
