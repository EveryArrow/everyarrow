import type { ModelDialect } from '../../hooks/useModelsConsole';

export type ModelSourceMode = 'connection' | 'ddl' | 'import';
export type ModelWorkspaceTab =
  | 'resources'
  | 'ddl'
  | 'schema'
  | 'relationships';

export const MODEL_DIALECT_OPTIONS: {
  value: ModelDialect;
  label: string;
  helper: string;
}[] = [
  {
    value: 'postgresql',
    label: 'PostgreSQL',
    helper: 'public schema, quoted identifiers, rich relational support',
  },
  {
    value: 'mysql',
    label: 'MySQL',
    helper: 'InnoDB-style tables, keys, and relationships',
  },
  {
    value: 'mssql',
    label: 'Microsoft SQL Server',
    helper: 'dbo-style schemas and SQL Server column types',
  },
];

export function modelDialectLabel(dialect: ModelDialect): string {
  return (
    MODEL_DIALECT_OPTIONS.find((option) => option.value === dialect)?.label ??
    dialect
  );
}

export function modelSourceLabel(
  modelKind?: string | null,
  sourceKind?: string | null
): string {
  if (modelKind === 'dittoe_resource' || sourceKind === 'connection_extract') {
    return 'Saved connection';
  }
  if (sourceKind === 'import') {
    return 'Imported model';
  }
  return 'SQL DDL';
}

export function modelWorkspaceTabs(sourceMode: ModelSourceMode) {
  return [
    ...(sourceMode === 'connection'
      ? ([{ value: 'resources', label: 'Resources' }] as const)
      : []),
    {
      value: 'ddl',
      label: sourceMode === 'connection' ? 'Generated DDL' : 'DDL',
    },
    { value: 'schema', label: 'Schema' },
    { value: 'relationships', label: 'Relationships' },
  ] as const;
}
