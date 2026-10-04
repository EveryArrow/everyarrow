export type FunctionType =
  | 'insert'
  | 'update'
  | 'update_list'
  | 'upsert'
  | 'delete'
  | 'hard_delete'
  | 'select_one'
  | 'select_all'
  | 'select_by_fk'
  | 'select_many'
  | 'count'
  | 'count_by_fk'
  | 'exists';

export const ALL_FUNCTIONS: FunctionType[] = [
  'insert',
  'update',
  'update_list',
  'upsert',
  'delete',
  'hard_delete',
  'select_one',
  'select_all',
  'select_by_fk',
  'select_many',
  'count',
  'count_by_fk',
  'exists',
];

export const DEFAULT_FUNCTIONS: FunctionType[] = [
  'upsert',
  'hard_delete',
  'update_list',
  'select_one',
  'select_all',
  'select_by_fk',
  'select_many',
  'count',
  'count_by_fk',
  'exists',
];

export const FUNCTION_LABELS: Record<FunctionType, string> = {
  insert: 'Insert',
  update: 'Update',
  update_list: 'Update List',
  upsert: 'Upsert',
  delete: 'Soft Delete',
  hard_delete: 'Hard Delete',
  select_one: 'Select One',
  select_all: 'Select All',
  select_by_fk: 'Select by FK',
  select_many: 'Select Many',
  count: 'Count',
  count_by_fk: 'Count by FK',
  exists: 'Exists',
};

export function getEffectiveFunctions(
  tableName: string,
  globalFunctions: FunctionType[],
  tableFunctionOverrides: Record<string, FunctionType[]>
): FunctionType[] {
  return tableFunctionOverrides[tableName] ?? globalFunctions;
}

export function toggleFoundryFunction(
  selected: FunctionType[],
  action: FunctionType
): FunctionType[] {
  if (
    (action === 'insert' || action === 'update') &&
    selected.some((value) => value === 'insert' || value === 'update')
  ) {
    return selected.filter((value) => value !== 'insert' && value !== 'update');
  }
  if (selected.includes(action))
    return selected.filter((value) => value !== action);
  if (action === 'upsert')
    return [
      ...selected.filter((value) => value !== 'insert' && value !== 'update'),
      'upsert',
    ];
  if (action === 'insert' || action === 'update') {
    return [
      ...selected.filter(
        (value) =>
          value !== 'upsert' && value !== 'insert' && value !== 'update'
      ),
      'insert',
      'update',
    ];
  }
  const otherDelete =
    action === 'delete'
      ? 'hard_delete'
      : action === 'hard_delete'
        ? 'delete'
        : null;
  return [...selected.filter((value) => value !== otherDelete), action];
}
