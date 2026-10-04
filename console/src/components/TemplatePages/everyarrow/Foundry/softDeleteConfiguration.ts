import type { Field } from '../../../../models/everyarrow/Field';

export interface SoftDeleteColumns {
  deleted_column: string;
  deleted_at_column: string;
}
export type TableFunctions =
  | string[]
  | { functions: string[]; soft_delete: SoftDeleteColumns };

export function deletionColumnOptions(
  fields: Field[],
  primaryKeys: string[] = []
) {
  const writable = fields.filter(
    (field) =>
      !primaryKeys.includes(field.name) &&
      !field.primary_key &&
      !field.isAutoIncrement &&
      !field.is_autoincrement &&
      !field.isGenerated &&
      !field.is_generated
  );
  return {
    flags: writable.filter(
      (field) => field.dataType === 'Boolean' && field.isNullable === false
    ),
    dates: writable.filter(
      (field) =>
        ['Date', 'DateTime', 'DateTimeWithTimeZone'].includes(field.dataType) &&
        field.isNullable === true
    ),
  };
}

export function configuredTableFunctions(
  table: string,
  functions: string[],
  columns?: SoftDeleteColumns
): TableFunctions {
  if (functions.length === 0)
    throw new Error(
      `${table}: select at least one service or remove the table.`
    );
  if (
    functions.includes('upsert') &&
    (functions.includes('insert') || functions.includes('update'))
  ) {
    throw new Error(`${table}: choose Upsert or Insert + Update, not both.`);
  }
  if (!functions.includes('delete')) return functions;
  if (functions.includes('hard_delete'))
    throw new Error(`${table}: choose either soft or hard delete.`);
  if (
    !columns?.deleted_column ||
    !columns.deleted_at_column ||
    columns.deleted_column === columns.deleted_at_column
  ) {
    throw new Error(
      `${table}: select a deletion boolean column and deletion date column.`
    );
  }
  return { functions, soft_delete: columns };
}
