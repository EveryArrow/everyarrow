import type { DataModelForeignKey } from '../../../../hooks/useModelsConsole';
import {
  ALL_FUNCTIONS,
  FUNCTION_LABELS,
  type FunctionType,
} from './functionTypes';

export function resourceRelationships(
  value: string | undefined
): DataModelForeignKey[] {
  if (!value) return [];
  try {
    const parsed: unknown = JSON.parse(value);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter((entry): entry is DataModelForeignKey => {
      if (!entry || typeof entry !== 'object') return false;
      const strings = (values: unknown): values is string[] =>
        Array.isArray(values) &&
        values.length > 0 &&
        values.every((value) => typeof value === 'string' && value.length > 0);
      return (
        strings(entry.columns) &&
        entry.references &&
        typeof entry.references.table === 'string' &&
        typeof entry.references.schema === 'string' &&
        strings(entry.references.columns) &&
        entry.columns.length === entry.references.columns.length
      );
    });
  } catch {
    return [];
  }
}

export function servicePlanLabels(
  functions: FunctionType[],
  relationships: DataModelForeignKey[]
): string[] {
  return functions.flatMap((fn) => {
    if (fn !== 'select_by_fk' && fn !== 'count_by_fk')
      return [FUNCTION_LABELS[fn]];
    const verb = fn === 'select_by_fk' ? 'Select' : 'Count';
    if (!relationships.length)
      return [`${verb} by relationship — metadata unavailable`];
    return [
      ...new Set(
        relationships.map(
          (relationship) =>
            `${verb} by ${relationship.references.schema}.${relationship.references.table} (${relationship.columns.join(', ')})`
        )
      ),
    ];
  });
}

export function resolveServiceFunctions(
  requested: FunctionType[],
  available: FunctionType[]
): FunctionType[] {
  const adapted =
    requested.includes('upsert') && !available.includes('upsert')
      ? [
          ...requested.filter((fn) => fn !== 'upsert'),
          'insert' as const,
          'update' as const,
        ]
      : requested;
  return [...new Set(adapted)].filter((fn) => available.includes(fn));
}

export interface ServicePlanTable {
  key: string;
  functions: FunctionType[];
  relationships: DataModelForeignKey[];
}

export function countServiceProcedures(tables: ServicePlanTable[]) {
  const counts = Object.fromEntries(
    ALL_FUNCTIONS.map((fn) => [fn, 0])
  ) as Record<FunctionType, number>;
  const unknown = new Set<FunctionType>();
  for (const table of tables) {
    // The SQL generator creates one FK function per ordered source-column group.
    const groups = new Set(
      table.relationships.map((fk) => JSON.stringify(fk.columns))
    );
    for (const fn of new Set(table.functions)) {
      if (fn === 'select_by_fk' || fn === 'count_by_fk') {
        if (!groups.size) unknown.add(fn);
        counts[fn] += groups.size;
      } else counts[fn]++;
    }
  }
  return {
    counts,
    unknown,
    total: Object.values(counts).reduce((sum, count) => sum + count, 0),
  };
}
