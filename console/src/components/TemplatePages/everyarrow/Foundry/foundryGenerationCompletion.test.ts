import { describe, expect, it, vi } from 'vitest';
import { completeFoundryGeneration } from './foundryGenerationCompletion';

describe('completeFoundryGeneration', () => {
  it('refreshes generated project data before opening the project', async () => {
    const calls: string[] = [];
    const openProject = vi.fn(() => calls.push('open'));
    const refreshProjects = vi.fn(async () => {
      calls.push('refresh');
    });

    await completeFoundryGeneration({
      projectId: 'project-1',
      openProject,
      refreshProjects,
    });

    expect(openProject).toHaveBeenCalledWith('project-1');
    expect(calls).toEqual(['refresh', 'open']);
  });

  it('keeps the wizard open when generated project data cannot be refreshed', async () => {
    const openProject = vi.fn();
    const refreshProjects = vi
      .fn()
      .mockRejectedValue(new Error('refresh failed'));

    await expect(
      completeFoundryGeneration({
        projectId: 'project-1',
        openProject,
        refreshProjects,
      })
    ).rejects.toThrow('refresh failed');

    expect(openProject).not.toHaveBeenCalled();
  });
});
