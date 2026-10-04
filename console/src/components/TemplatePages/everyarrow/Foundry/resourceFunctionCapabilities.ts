import type { Resource } from '../../../../models/everyarrow/Resource';
import { ALL_FUNCTIONS, type FunctionType } from './functionTypes';
import { resolveServiceFunctions } from './servicePlan';
export const FUNCTION_META: Record<
  FunctionType,
  { description: string; requires?: 'pk' | 'fk' }
> = {
  insert: { description: 'Create a new record' },
  update: { description: 'Update a record by primary key', requires: 'pk' },
  update_list: {
    description:
      'Apply the same supplied field changes to a list of primary keys',
    requires: 'pk',
  },
  upsert: { description: 'Insert a new record or update if it already exists', requires: 'pk' },
  delete: {
    description: 'Soft-delete a record by primary key',
    requires: 'pk',
  },
  hard_delete: {
    description: 'Permanently delete a record by primary key',
    requires: 'pk',
  },
  select_one: {
    description: 'Fetch a single record by primary key',
    requires: 'pk',
  },
  select_all: { description: 'Fetch a page of records with optional filters' },
  select_by_fk: {
    description: 'Fetch a page of records matching a foreign key',
    requires: 'fk',
  },
  select_many: {
    description: 'Fetch multiple records by a list of primary keys',
    requires: 'pk',
  },
  count: { description: 'Count all records' },
  count_by_fk: {
    description: 'Count records grouped by a foreign key value',
    requires: 'fk',
  },
  exists: {
    description: 'Check if a record exists by primary key',
    requires: 'pk',
  },
};


function splitMetadataList(value: string | undefined) { return value?.split(',').map(item => item.trim()).filter(Boolean) ?? []; }
export function plannedFoundryFunctions(resource: Pick<Resource, 'resourceProperties'>, functions: FunctionType[]) {
  return resolveServiceFunctions(functions, supportedFoundryFunctions(resource, ALL_FUNCTIONS));
}
export function supportedFoundryFunctions(
  resource: Pick<Resource, 'resourceProperties'>,
  functions: FunctionType[]
) {
  const properties = resource.resourceProperties;
  if (properties.constraintMetadata !== 'jdbc') return functions;

  const primaryKeys = splitMetadataList(properties.primaryKeys);
  const hasPk = primaryKeys.length > 0;
  const databaseOwned = new Set(splitMetadataList(properties.databaseOwnedColumns));
  const callerSuppliedKeys = primaryKeys.every(key => !databaseOwned.has(key));
  const hasFk = splitMetadataList(properties.foreignKeys).length > 0;
  const isView =
    properties.resourceType?.toUpperCase().includes('VIEW') ?? false;
  return functions.filter((fn) => {
    const requirement = FUNCTION_META[fn].requires;
    return (
      (!isView || fn === 'select_all' || fn === 'count') &&
      (fn !== 'upsert' || callerSuppliedKeys) &&
      (requirement !== 'pk' || hasPk) &&
      (requirement !== 'fk' || hasFk)
    );
  });
}
