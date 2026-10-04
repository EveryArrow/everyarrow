import { beforeEach, describe, expect, it, vi } from 'vitest';

const { sendQuery, sendEvent } = vi.hoisted(() => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));

vi.mock('../hooks/useBackend', () => ({ sendQuery, sendEvent }));

import {
  archiveProject,
  createProject,
  getProject,
  listProjects,
  resolveDefaultProject,
  updateProjectName,
} from './projectService';

const project = {
  id: 'project-1',
  customer_id: 'customer-1',
  name: 'Project One',
  description: null,
  status: 'ACTIVE',
  is_default: false,
  created_at: '2026-08-04T00:00:00Z',
  updated_at: '2026-08-04T00:00:00Z',
};

describe('platform project service', () => {
  it('uses the canonical update service for rename preview and confirmation', async () => {
    const changes = [{ method: 'GET', old_url: '/old/sales/items', new_url: '/new/sales/items' }];
    sendEvent.mockResolvedValue({ ...project, name: 'New', old_name: project.name, route_changes: changes });
    await updateProjectName(project.id, { name: 'New', preview: true });
    await updateProjectName(project.id, { name: 'New', confirmed: true, expected_name: project.name, expected_route_changes: changes });
    expect(sendEvent).toHaveBeenNthCalledWith(1, expect.any(AbortController), {
      type: 'update_project', params: { id: project.id, project_id: project.id, name: 'New', preview: true },
    });
    expect(sendEvent).toHaveBeenNthCalledWith(2, expect.any(AbortController), {
      type: 'update_project', params: { id: project.id, project_id: project.id, name: 'New', confirmed: true,
        expected_name: project.name, expected_route_changes: changes },
    });
  });
  beforeEach(() => {
    sendQuery.mockReset();
    sendEvent.mockReset();
  });

  it('lists and gets projects without trusting a browser customer id', async () => {
    sendQuery.mockResolvedValueOnce([project]).mockResolvedValueOnce(project);

    await expect(listProjects(true)).resolves.toEqual([project]);
    await expect(getProject(project.id)).resolves.toEqual(project);
    expect(sendQuery).toHaveBeenNthCalledWith(1, null, {
      type: 'get_projects',
      params: { include_archived: true },
    });
    expect(sendQuery).toHaveBeenNthCalledWith(2, null, {
      type: 'get_project',
      params: { id: project.id, project_id: project.id },
    });
  });

  it('trims create fields and archives only by project id', async () => {
    sendEvent.mockResolvedValueOnce(project).mockResolvedValueOnce({
      ...project,
      status: 'ARCHIVED',
    });

    await createProject({ name: '  Project One  ', description: '  Test  ' });
    await archiveProject(project.id);

    expect(sendEvent).toHaveBeenNthCalledWith(1, expect.any(AbortController), {
      type: 'create_project',
      params: { name: 'Project One', description: 'Test' },
    });
    expect(sendEvent).toHaveBeenNthCalledWith(2, expect.any(AbortController), {
      type: 'archive_project',
      params: { id: project.id },
    });
  });

  it('surfaces backend failures instead of claiming success', async () => {
    sendEvent.mockResolvedValue({
      status: 'error',
      message: 'Project name already exists',
    });

    await expect(createProject({ name: 'Duplicate' })).rejects.toThrow(
      'Project name already exists'
    );
  });

  it('resolves the authenticated customer default without browser scope', async () => {
    sendQuery.mockResolvedValue({ ...project, is_default: true });

    await expect(resolveDefaultProject()).resolves.toMatchObject({
      id: project.id,
      is_default: true,
    });
    expect(sendQuery).toHaveBeenCalledWith(null, {
      type: 'resolve_default_project',
      params: {},
    });
  });
});
