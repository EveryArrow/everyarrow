export interface FoundryGenerationCompletion {
  projectId: string;
  openProject: (projectId: string) => void;
  refreshProjects: () => Promise<unknown>;
}

export async function completeFoundryGeneration({
  projectId,
  openProject,
  refreshProjects,
}: FoundryGenerationCompletion) {
  await refreshProjects();
  openProject(projectId);
}
