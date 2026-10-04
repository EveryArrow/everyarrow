import { ServiceOptions } from './ServiceOptions';
import type { DataModelTable } from '../../../../hooks/useModelsConsole';
import type { FunctionConfig } from '../../../FoundryServerResources';
import { plannedFoundryFunctions } from './resourceFunctionCapabilities';
import { ALL_FUNCTIONS, type FunctionType } from './functionTypes';
import { SoftDeleteColumnSelectors } from './SoftDeleteColumnSelectors';

export function modelFunctions(
  table: DataModelTable,
  functions: FunctionType[]
) {
  return plannedFoundryFunctions(
    {
      resourceProperties: {
        constraintMetadata: 'jdbc',
        primaryKeys: table.primary_key.join(','),
        foreignKeys: table.foreign_keys.flatMap((key) => key.columns).join(','),
        resourceType: 'TABLE',
      },
    },
    functions
  );
}

export function ModelTableFunctions({
  table,
  config,
}: {
  table: DataModelTable;
  config: FunctionConfig;
}) {
  const selected = modelFunctions(
    table,
    config.tableFunctionOverrides[table.full_name] ?? config.globalFunctions
  );
  const available = modelFunctions(table, ALL_FUNCTIONS);
  const columns = table.columns.filter(
    (column) => !column.primary_key && !table.primary_key.includes(column.name)
  );
  const nativeType = (type: string) => type.trim().toLowerCase();
  const options = {
    flags: columns.filter(
      (column) =>
        ['boolean', 'bool'].includes(nativeType(column.type)) &&
        column.nullable === false
    ),
    dates: columns.filter(
      (column) =>
        [
          'date',
          'timestamp',
          'timestamptz',
          'timestamp without time zone',
          'timestamp with time zone',
        ].includes(nativeType(column.type)) && column.nullable === true
    ),
  };
  return (
    <ServiceOptions
      available={available}
      selected={selected}
      relationships={table.foreign_keys}
      onChange={(functions) =>
        config.onTableFunctionsChange(table.full_name, functions)
      }
      softDeleteControls={
        <SoftDeleteColumnSelectors
          options={options}
          value={
            config.softDeleteColumns?.[table.full_name] ?? {
              deleted_column: '',
              deleted_at_column: '',
            }
          }
          onChange={(value) =>
            config.onSoftDeleteChange?.(table.full_name, value)
          }
        />
      }
    />
  );
}
