import { useState, type ReactNode } from 'react';
import type { FunctionConfig } from '../../../FoundryServerResources';
import { ALL_FUNCTIONS, type FunctionType } from './functionTypes';
import { configuredTableFunctions } from './softDeleteConfiguration';
import type { ServicePlanTable } from './servicePlan';
import { ServiceOptions } from './ServiceOptions';
import { ProcedureSummary } from './ProcedureSummary';

export function ServicesStep({
  tables,
  config,
  onDefaultsChange,
  onReset,
  onApplyAll,
  renderDetails,
}: {
  tables: ServicePlanTable[];
  config: FunctionConfig;
  onDefaultsChange: (functions: FunctionType[]) => void;
  onReset: (key: string) => void;
  onApplyAll: () => void;
  renderDetails: (key: string) => ReactNode;
}) {
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState('all');
  const [expanded, setExpanded] = useState<string | null>(null);
  const [confirm, setConfirm] = useState(false);
  const [notice, setNotice] = useState('');
  const customized = (key: string) =>
    config.tableFunctionOverrides[key] !== undefined;
  const issues = new Map<string, string>();
  for (const table of tables) {
    try {
      configuredTableFunctions(
        table.key,
        table.functions,
        config.softDeleteColumns?.[table.key]
      );
    } catch (error) {
      issues.set(
        table.key,
        error instanceof Error ? error.message : 'Check configuration.'
      );
    }
  }
  const visible = tables.filter(
    (table) =>
      table.key.toLowerCase().includes(search.toLowerCase()) &&
      (filter !== 'custom' || customized(table.key)) &&
      (filter !== 'attention' || issues.has(table.key))
  );
  const actionClass =
    'rounded-md border border-border px-3 py-2 text-sm hover:bg-muted disabled:opacity-40';
  return (
    <div className="max-w-4xl space-y-4">
      <div>
        <h2 className="text-lg font-medium">Select services</h2>
        <p className="text-sm text-muted-foreground">
          Set defaults once. Customize only the tables that need something
          different. Nothing is generated until the final Generate action.
        </p>
      </div>
      <ProcedureSummary tables={tables} />
      <section
        className="rounded-xl border border-border border-t-[#FF9935] bg-card p-4"
        aria-label="Defaults for all tables"
      >
        <div className="flex flex-wrap justify-between gap-2">
          <h3 className="font-medium">Defaults for all tables</h3>
          <span className="text-xs text-muted-foreground">
            {tables.filter((table) => !customized(table.key)).length} of{' '}
            {tables.length} using defaults
          </span>
        </div>
        <ServiceOptions
          global
          available={ALL_FUNCTIONS}
          selected={config.globalFunctions}
          relationships={[]}
          onChange={(functions) => {
            onDefaultsChange(functions);
            setNotice('Defaults updated. Table customizations were kept.');
          }}
        />
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-xs text-muted-foreground">
            Changes update tables using defaults.
          </span>
          <button
            type="button"
            className={actionClass}
            onClick={() => setConfirm(true)}
          >
            Apply to all tables…
          </button>
        </div>
        {confirm && (
          <div
            role="group"
            aria-label="Replace table customizations"
            className="mt-3 rounded-md border border-[#FF9935] p-3"
          >
            <p className="text-sm">
              Replace all table service customizations with these defaults?
              Saved deletion-column mappings will be retained.
            </p>
            <div className="mt-2 flex flex-wrap gap-2">
              <button
                type="button"
                className={actionClass}
                onClick={() => setConfirm(false)}
              >
                Keep customizations
              </button>
              <button
                type="button"
                className={actionClass}
                onClick={() => {
                  onApplyAll();
                  setConfirm(false);
                  setNotice(
                    'Defaults applied to all tables. Service customizations cleared.'
                  );
                }}
              >
                Replace all
              </button>
            </div>
          </div>
        )}
      </section>
      {notice && (
        <p role="status" className="text-sm text-muted-foreground">
          {notice}
        </p>
      )}
      <div className="flex flex-wrap gap-2">
        <input
          type="search"
          aria-label="Search tables"
          placeholder="Search tables…"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          className="min-w-0 flex-1 rounded-md border border-border bg-background p-2 text-sm"
        />
        <select
          aria-label="Filter tables"
          value={filter}
          onChange={(event) => setFilter(event.target.value)}
          className="rounded-md border border-border bg-background p-2 text-sm"
        >
          <option value="all">All tables ({tables.length})</option>
          <option value="custom">
            Customized ({tables.filter((table) => customized(table.key)).length}
            )
          </option>
          <option value="attention">Needs attention ({issues.size})</option>
        </select>
      </div>
      <div className="divide-y divide-border rounded-xl border border-border">
        {visible.map((table) => {
          const f = table.functions;
          const writes = f.includes('upsert')
            ? 'Upsert'
            : f.includes('insert')
              ? f.includes('update')
                ? 'Insert + Update'
                : 'Insert only'
              : 'Off';
          const deletion = f.includes('hard_delete')
            ? 'Hard Delete'
            : f.includes('delete')
              ? 'Soft Delete'
              : 'Off';
          const adapted =
            !customized(table.key) &&
            config.globalFunctions.includes('upsert') &&
            !f.includes('upsert') &&
            f.includes('insert');
          return (
            <section key={table.key} aria-label={table.key}>
              <div className="grid items-center gap-3 p-3 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)_auto]">
                <div className="min-w-0">
                  <h3 className="break-words text-sm font-medium">
                    {table.key}
                  </h3>
                  <p className="text-xs text-muted-foreground">
                    {customized(table.key) ? 'Customized' : 'Using defaults'}
                  </p>
                </div>
                <div className="text-sm">
                  <span className="text-xs text-muted-foreground">
                    Writes:{' '}
                  </span>
                  {writes}
                  {adapted && (
                    <p className="text-xs text-muted-foreground">
                      Adapted · Upsert unavailable
                    </p>
                  )}
                </div>
                <div className="text-sm">
                  <span className="text-xs text-muted-foreground">
                    Deletion:{' '}
                  </span>
                  {deletion}
                </div>
                <button
                  type="button"
                  className={actionClass}
                  aria-expanded={expanded === table.key}
                  aria-label={`${expanded === table.key ? 'Close' : 'Edit'} ${table.key}`}
                  onClick={() =>
                    setExpanded(expanded === table.key ? null : table.key)
                  }
                >
                  {expanded === table.key ? 'Close' : 'Edit'}
                </button>
              </div>
              {issues.has(table.key) && (
                <p role="alert" className="px-3 pb-3 text-sm text-amber-700">
                  {issues.get(table.key)}
                </p>
              )}
              {expanded === table.key && (
                <div className="border-t border-border bg-muted/30 p-4">
                  <div className="flex justify-end">
                    <button
                      type="button"
                      disabled={!customized(table.key)}
                      className={actionClass}
                      onClick={() => {
                        onReset(table.key);
                        setNotice(`${table.key} reset to defaults.`);
                      }}
                    >
                      Reset to defaults
                    </button>
                  </div>
                  {renderDetails(table.key)}
                </div>
              )}
            </section>
          );
        })}
        {!visible.length && (
          <p className="p-4 text-sm text-muted-foreground">
            No matching tables.
          </p>
        )}
      </div>
    </div>
  );
}
