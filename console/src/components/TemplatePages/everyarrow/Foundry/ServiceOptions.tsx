import { useState, type ReactNode } from 'react';
import type { DataModelForeignKey } from '../../../../hooks/useModelsConsole';
import {
  ALL_FUNCTIONS,
  FUNCTION_LABELS,
  type FunctionType,
  toggleFoundryFunction,
} from './functionTypes';
import { servicePlanLabels } from './servicePlan';

export function ServiceOptions({
  available,
  selected,
  relationships,
  onChange,
  softDeleteControls,
  global = false,
}: {
  available: FunctionType[];
  selected: FunctionType[];
  relationships: DataModelForeignKey[];
  onChange: (functions: FunctionType[]) => void;
  softDeleteControls?: ReactNode;
  global?: boolean;
}) {
  const [notice, setNotice] = useState('');
  const toggle = (fn: FunctionType) => {
    const wasOn =
      selected.includes(fn) || (fn === 'insert' && selected.includes('update'));
    onChange(
      toggleFoundryFunction(selected, fn).filter((value) =>
        available.includes(value)
      )
    );
    const messages: Partial<Record<FunctionType, string>> = {
      upsert:
        'Upsert enabled. Insert and Update disabled where Upsert is supported.',
      insert: 'Insert/Update enabled where supported. Upsert disabled.',
      hard_delete: 'Hard Delete enabled. Soft Delete disabled.',
      delete:
        'Soft Delete enabled. Hard Delete disabled. Configure deletion columns for each table.',
    };
    setNotice(
      wasOn
        ? `${FUNCTION_LABELS[fn]} disabled.`
        : (messages[fn] ?? `${FUNCTION_LABELS[fn]} enabled.`)
    );
  };
  const control = (fn: FunctionType, label = FUNCTION_LABELS[fn]) => (
    <label key={fn} className="flex items-center gap-3 text-sm">
      <span className="relative inline-flex shrink-0">
        <input
          type="checkbox"
          role="switch"
          aria-label={label}
          checked={
            selected.includes(fn) ||
            (fn === 'insert' && selected.includes('update'))
          }
          disabled={!available.includes(fn)}
          onChange={() => toggle(fn)}
          className="peer h-5 w-9 cursor-pointer appearance-none rounded-full bg-gray-300 checked:bg-[#FF9935] disabled:cursor-not-allowed disabled:opacity-40"
        />
        <span
          aria-hidden="true"
          className="pointer-events-none absolute left-0.5 top-0.5 h-4 w-4 rounded-full bg-white transition-transform peer-checked:translate-x-4"
        />
      </span>
      <span className={!available.includes(fn) ? 'text-muted-foreground' : ''}>
        {label}
      </span>
    </label>
  );
  const ordinary = ALL_FUNCTIONS.filter(
    (fn) =>
      !['insert', 'update', 'upsert', 'delete', 'hard_delete'].includes(fn)
  );
  return (
    <div className="space-y-4 py-3 text-foreground">
      <div className="grid gap-5 sm:grid-cols-2">
        <fieldset className="space-y-3">
          <legend className="mb-2 text-xs text-muted-foreground">
            WRITE SERVICES
          </legend>
          {control('upsert')}
          {control(
            'insert',
            available.includes('update') || global
              ? 'Insert + Update'
              : 'Insert only'
          )}
        </fieldset>
        <fieldset className="space-y-3">
          <legend className="mb-2 text-xs text-muted-foreground">
            DELETE SERVICES
          </legend>
          {control('hard_delete')}
          {control('delete')}
        </fieldset>
      </div>
      <p className="rounded-md bg-[#FF9935]/10 p-2 text-xs">
        {global
          ? 'When Upsert is unavailable, use Insert + Update where supported. Keyless tables use Insert only; views retain supported reads.'
          : !available.includes('insert')
            ? 'Read-only source: only supported read services are available.'
            : !available.includes('update')
              ? 'No primary key: key-based operations are unavailable.'
              : !available.includes('upsert')
                ? 'Database-generated key: Insert + Update replaces the Upsert default.'
                : 'Upsert accepts one item or a batch of up to 1,000 items.'}
      </p>
      {selected.includes('delete') &&
        (global ? (
          <p className="text-sm text-muted-foreground">
            Set deletion columns on each table that needs attention. Hard Delete
            will not be substituted.
          </p>
        ) : (
          softDeleteControls
        ))}
      {notice && (
        <p role="status" className="text-sm text-muted-foreground">
          {notice}
        </p>
      )}
      <details open={!global}>
        <summary className="cursor-pointer text-sm">
          Other service {global ? 'defaults' : 'choices'}
        </summary>
        <div className="mt-3 grid gap-3 sm:grid-cols-2">
          {ordinary.map((fn) =>
            control(
              fn,
              fn === 'select_by_fk'
                ? 'Select by each FK'
                : fn === 'count_by_fk'
                  ? 'Count by each FK'
                  : FUNCTION_LABELS[fn]
            )
          )}
        </div>
      </details>
      {!global &&
        selected.some(
          (fn) => fn === 'select_by_fk' || fn === 'count_by_fk'
        ) && (
          <section>
            <h4 className="text-xs text-muted-foreground">
              FOREIGN-KEY SERVICES
            </h4>
            <ul className="mt-2 space-y-1 text-sm">
              {servicePlanLabels(
                selected.filter(
                  (fn) => fn === 'select_by_fk' || fn === 'count_by_fk'
                ),
                relationships
              ).map((label) => (
                <li key={label}>{label}</li>
              ))}
            </ul>
          </section>
        )}
    </div>
  );
}
