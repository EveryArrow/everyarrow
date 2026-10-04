import type { PlatformProject } from './types';

export const projectArchiveConfirmation = (project: PlatformProject) =>
  `Archive ${project.name}? Its resources and audit history will be retained, but the project will no longer accept new work.`;
