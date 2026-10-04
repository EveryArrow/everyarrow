import { describe, expect, it, vi } from 'vitest';
import type { PlatformProject } from './types';

vi.mock('./projectService', () => ({
  listProjects: vi.fn(),
  resolveDefaultProject: vi.fn(),
}));

import { listProjects, resolveDefaultProject } from './projectService';
import { chooseCurrentProject, ensureCurrentProject } from './currentProject';

const project = (
  id: string,
  isDefault = false,
  status: PlatformProject['status'] = 'ACTIVE'
): PlatformProject => ({
  id,
  customer_id: 'customer-1',
  name: id,
  status,
  is_default: isDefault,
  created_at: '2026-08-11T00:00:00Z',
  updated_at: '2026-08-11T00:00:00Z',
});

describe('current project selection', () => {
  it('preserves a valid remembered project before the default', () => {
    expect(
      chooseCurrentProject(
        [project('default', true), project('remembered')],
        'remembered'
      )?.id
    ).toBe('remembered');
  });

  it('falls back to the default for missing or archived remembered projects', () => {
    const projects = [
      project('default', true),
      project('archived', false, 'ARCHIVED'),
    ];
    expect(chooseCurrentProject(projects, null)?.id).toBe('default');
    expect(chooseCurrentProject(projects, 'archived')?.id).toBe('default');
    expect(chooseCurrentProject(projects, 'missing')?.id).toBe('default');
  });

  it('returns null when the backend must create the default', () => {
    expect(chooseCurrentProject([project('ordinary')], null)).toBeNull();
  });

  it('resolves the backend default when no current/default project exists', async () => {
    vi.mocked(listProjects).mockResolvedValue([project('ordinary')]);
    vi.mocked(resolveDefaultProject).mockResolvedValue(
      project('default', true)
    );

    await expect(ensureCurrentProject()).resolves.toMatchObject({
      id: 'default',
    });
    expect(resolveDefaultProject).toHaveBeenCalledOnce();
  });

  it('uses an existing default without asking the backend to create one', async () => {
    vi.mocked(listProjects).mockResolvedValue([project('default', true)]);
    vi.mocked(resolveDefaultProject).mockClear();

    await expect(ensureCurrentProject()).resolves.toMatchObject({
      id: 'default',
    });
    expect(resolveDefaultProject).not.toHaveBeenCalled();
  });
});
