export function executionArtifacts(details: unknown, executionId: string | undefined, projectId: string | null) {
  if (!details || typeof details !== 'object' || !('execution_context' in details)) return null;
  const context = details.execution_context;
  if (!context || typeof context !== 'object' || !('artifact_directory' in context)
      || typeof context.artifact_directory !== 'string') return null;
  const directory = context.artifact_directory;
  const parts = directory.split('/');
  if (parts.length !== 8 || parts[0] !== 'customers' || parts[2] !== 'orchestrations' || parts[5] !== 'pipelines'
      || !parts.every(part => /^[a-zA-Z0-9-]+$/.test(part))) return null;
  const params = new URLSearchParams({ workspace_tab: 'runs', orchestration_id: parts[3],
    group_execution_id: parts[4], metadata_id: parts[6] });
  if (projectId) params.set('project_id', projectId);
  if (executionId) params.set('execution_id', executionId);
  return { directory, logsUrl: executionId && projectId ? `/pipelines?${params}` : null };
}
