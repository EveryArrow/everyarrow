import type { PlatformProject } from '../../../../projects/types';

const formatDate = (value?: string | null) =>
  value
    ? new Intl.DateTimeFormat(undefined, {
        dateStyle: 'medium',
        timeStyle: 'short',
      }).format(new Date(value))
    : 'Not available';

export default function ProjectOverview({
  project,
}: {
  project: PlatformProject;
}) {
  return (
    <div className="mx-auto max-w-5xl space-y-5">
      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <h2 className="text-xl font-semibold text-slate-950">
          Project overview
        </h2>
        <p className="mt-2 max-w-3xl text-sm text-slate-600">
          {project.description ||
            'This project has no description yet. Product resources remain owned by their canonical EveryArrow services.'}
        </p>
      </div>
      <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {[
          ['Status', project.status],
          ['Project ID', project.id],
          ['Updated', formatDate(project.updated_at)],
          ['Created', formatDate(project.created_at)],
        ].map(([label, value]) => (
          <div
            key={label}
            className="min-w-0 rounded-xl border border-slate-200 bg-white p-4 shadow-sm"
          >
            <dt className="text-xs font-semibold uppercase tracking-wide text-slate-500">
              {label}
            </dt>
            <dd className="mt-2 break-words text-sm font-medium text-slate-900">
              {value}
            </dd>
          </div>
        ))}
      </dl>
    </div>
  );
}
