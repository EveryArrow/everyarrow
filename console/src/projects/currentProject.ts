import { activeProjectId, rememberActiveProject } from './activeProject';
import { listProjects, resolveDefaultProject } from './projectService';
import type { PlatformProject } from './types';

export const chooseCurrentProject = (
  projects: PlatformProject[],
  rememberedProjectId: string | null
): PlatformProject | null => {
  const activeProjects = projects.filter(
    (project) => project.status === 'ACTIVE'
  );
  return (
    activeProjects.find((project) => project.id === rememberedProjectId) ||
    activeProjects.find((project) => project.is_default) ||
    null
  );
};

export const ensureCurrentProject = async (): Promise<PlatformProject> => {
  const projects = await listProjects(false);
  const current = chooseCurrentProject(projects, activeProjectId());
  const resolved = current || (await resolveDefaultProject());
  rememberActiveProject(resolved.id);
  return resolved;
};
