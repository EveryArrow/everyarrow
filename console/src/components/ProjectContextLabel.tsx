import { useProject } from '../projects/useProjects';

export default function ProjectContextLabel({
  projectId,
}: {
  projectId?: string | null | undefined;
}) {
  const project = useProject(projectId || undefined);
  const name = !projectId
    ? 'Select a project'
    : project.error
      ? 'Project unavailable'
      : project.data?.id === projectId
        ? project.data.name
        : 'Loading project…';
  return (
    <span
      className="inline-flex min-w-0 items-baseline gap-2"
      title={projectId || undefined}
    >
      <span className="text-xs font-medium uppercase tracking-wide opacity-75">
        Project:
      </span>
      <strong className="max-w-[24rem] truncate text-sm" title={name}>
        {name}
      </strong>
    </span>
  );
}
