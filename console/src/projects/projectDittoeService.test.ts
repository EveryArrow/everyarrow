import { beforeEach, describe, expect, it, vi } from 'vitest';

const { sendQuery, sendEvent } = vi.hoisted(() => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));

vi.mock('../hooks/useBackend', () => ({ sendQuery, sendEvent }));

import {
  addProjectPipelineMapping,
  createProjectOrchestration,
  listDittoeRunnerProviders,
  listProjectOrchestrations,
  listProjectPipelines,
  removeProjectPipelineMapping,
  selectInitialDittoeRunnerProvider,
  startDittoeOrchestration,
  startProjectOrchestration,
  updateProjectOrchestration,
  updateProjectPipeline,
} from './projectDittoeService';
import type { PipelineMetadata } from '../models/everyarrow/PipelineMetadata';

describe('project DITTOE service', () => {
  beforeEach(() => {
    sendQuery.mockReset();
    sendEvent.mockReset();
  });

  it('loads only through an explicit project filter', async () => {
    sendQuery.mockResolvedValue([]);

    await listProjectOrchestrations('project-1');
    await listProjectPipelines('project-1');

    expect(sendQuery).toHaveBeenCalledWith(null, {
      type: 'get_pipeline_metadata_groups',
      params: {
        project_id: 'project-1',
        include_pipeline_metadata: 'names_only',
      },
    });
    expect(sendQuery).toHaveBeenCalledWith(null, {
      type: 'get_pipeline_metadatas',
      params: { project_id: 'project-1', info_level: 'basic' },
    });
  });

  it('includes project_id when creating an orchestration', async () => {
    sendEvent.mockResolvedValue({ status: 'success' });

    await createProjectOrchestration('project-1', {
      name: 'Daily Load',
      pipeline_metadata_ids: ['pipeline-1'],
    });

    expect(sendEvent).toHaveBeenCalledWith(null, {
      type: 'create_pipeline_metadata_group',
      params: {
        project_id: 'project-1',
        name: 'Daily Load',
        pipeline_metadata_ids: ['pipeline-1'],
      },
    });
  });

  it('includes project_id in update, add, remove, and start actions', async () => {
    sendEvent.mockResolvedValue({ status: 'success' });

    await updateProjectOrchestration('project-1', 'group-1', {
      name: '  Daily Load  ',
    });
    await addProjectPipelineMapping('project-1', 'group-1', 'pipeline-1');
    await removeProjectPipelineMapping('project-1', 'group-1', 'pipeline-1');
    await startProjectOrchestration('project-1', 'group-1', 'EC2');

    expect(sendEvent).toHaveBeenNthCalledWith(1, null, {
      type: 'update_pipeline_metadata_group',
      params: {
        project_id: 'project-1',
        id: 'group-1',
        name: 'Daily Load',
      },
    });
    expect(sendEvent).toHaveBeenNthCalledWith(2, null, {
      type: 'add_pipeline_metadata_mapping',
      params: {
        project_id: 'project-1',
        group_id: 'group-1',
        id: 'pipeline-1',
      },
    });
    expect(sendEvent).toHaveBeenNthCalledWith(3, null, {
      type: 'delete_pipeline_metadata_mapping',
      params: {
        project_id: 'project-1',
        group_id: 'group-1',
        id: 'pipeline-1',
      },
    });
    expect(sendEvent).toHaveBeenNthCalledWith(4, null, {
      type: 'start_pipeline_metadata_group',
      params: {
        project_id: 'project-1',
        pipelineMetadataGroupId: 'group-1',
        runner_provider: 'EC2',
      },
    });
  });

  it('lists only available runner providers', async () => {
    sendQuery.mockResolvedValue({
      providers: [
        { provider: 'DOCKER', available: true, default: true },
        { provider: 'EC2', available: false, default: false },
      ],
    });

    await expect(listDittoeRunnerProviders()).resolves.toEqual([
      { provider: 'DOCKER', available: true, default: true },
    ]);
    expect(sendQuery).toHaveBeenCalledWith(null, {
      type: 'get_dittoe_runner_providers',
      params: {},
    });
  });

  it('starts a non-project wizard orchestration with the selected provider', async () => {
    sendEvent.mockResolvedValue({ status: 'success' });

    await startDittoeOrchestration('group-1', 'DOCKER');

    expect(sendEvent).toHaveBeenCalledWith(null, {
      type: 'start_pipeline_metadata_group',
      params: {
        pipelineMetadataGroupId: 'group-1',
        runner_provider: 'DOCKER',
      },
    });
  });

  it('surfaces a wizard start rejection to the caller', async () => {
    sendEvent.mockResolvedValue({
      status: 'error',
      message: 'Selected runner provider is unavailable',
    });

    await expect(
      startDittoeOrchestration('group-1', 'DOCKER')
    ).rejects.toThrow('Selected runner provider is unavailable');
  });

  it('selects only a configured default or an unambiguous sole provider', () => {
    expect(
      selectInitialDittoeRunnerProvider([
        { provider: 'DOCKER', available: true, default: false },
        { provider: 'EC2', available: true, default: true },
      ])
    ).toBe('EC2');
    expect(
      selectInitialDittoeRunnerProvider([
        { provider: 'DOCKER', available: true, default: false },
      ])
    ).toBe('DOCKER');
    expect(
      selectInitialDittoeRunnerProvider([
        { provider: 'DOCKER', available: true, default: false },
        { provider: 'EC2', available: true, default: false },
      ])
    ).toBeNull();
    expect(
      selectInitialDittoeRunnerProvider([
        { provider: 'DOCKER', available: true, default: false },
        { provider: 'EC2', available: false, default: true },
      ])
    ).toBe('DOCKER');
    expect(selectInitialDittoeRunnerProvider([])).toBeNull();
  });

  it('surfaces cross-project failures without claiming success', async () => {
    sendEvent.mockResolvedValue({
      status: 'error',
      message: 'Group and pipeline must belong to the requested project',
    });

    await expect(
      addProjectPipelineMapping('project-1', 'group-1', 'foreign-pipeline')
    ).rejects.toThrow(
      'Group and pipeline must belong to the requested project'
    );
  });

  it('includes project_id when updating a pipeline', async () => {
    sendEvent.mockResolvedValue({ status: 'success' });
    const pipelineMetadata = { id: 'pipeline-1' } as PipelineMetadata;

    await updateProjectPipeline('project-1', 'pipeline-1', {
      pipelineMetadata,
      sourceServerId: 101,
      targetServerId: 102,
    });

    expect(sendEvent).toHaveBeenCalledWith(null, {
      type: 'update_pipeline_metadata',
      params: {
        project_id: 'project-1',
        id: 'pipeline-1',
        pipeline_metadata: pipelineMetadata,
        source_server_id: 101,
        target_server_id: 102,
      },
    });
  });
});
