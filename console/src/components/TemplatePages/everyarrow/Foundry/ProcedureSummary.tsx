import { ALL_FUNCTIONS, FUNCTION_LABELS } from './functionTypes';
import { countServiceProcedures, type ServicePlanTable } from './servicePlan';

export function ProcedureSummary({ tables }: { tables: ServicePlanTable[] }) {
  const { counts, unknown, total } = countServiceProcedures(tables);
  return (
    <section
      aria-label="Procedure summary"
      className="rounded-xl border border-border bg-card p-4"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-medium">Procedure summary</h3>
        <strong aria-live="polite">
          {unknown.size ? `At least ${total}` : total} procedures ·{' '}
          {tables.length} tables
        </strong>
      </div>
      <dl className="mt-3 grid grid-cols-1 gap-x-8 gap-y-2 sm:grid-cols-2">
        {ALL_FUNCTIONS.map((fn) => (
          <div key={fn} className="flex justify-between gap-4 text-sm">
            <dt>{FUNCTION_LABELS[fn]}</dt>
            <dd className="tabular-nums">
              {unknown.has(fn)
                ? `${counts[fn]} + pending metadata`
                : counts[fn]}
            </dd>
          </div>
        ))}
      </dl>
      <p className="mt-3 text-xs text-muted-foreground">
        Includes every selected table, regardless of search or filter. Each
        foreign-key column group counts as one procedure per selected FK
        operation.
      </p>
    </section>
  );
}
