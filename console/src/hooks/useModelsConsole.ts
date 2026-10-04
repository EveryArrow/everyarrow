import useSWR, { type ScopedMutator } from 'swr';
import { toast } from 'sonner';
import { sendEvent, sendQuery } from './useBackend';
import { unwrapResponse } from '../utils/unwrapResponse';
import { unwrapArrayResponse } from '../utils/resourcePayload';
import { MODELS_FEATURE_ENABLED } from '../modules/consoleModules';

export type ModelDialect = 'postgresql' | 'mysql' | 'mssql';
export type DataModelKind = 'ddl' | 'dittoe_resource';

export interface DataModelField {
  position: number;
  table_schema: string;
  table_name: string;
  name: string;
  label: string;
  type_name: string;
  nullable: boolean;
}

export interface DataModelColumn {
  schema: string;
  table: string;
  position: number;
  name: string;
  type: string;
  nullable: boolean;
  primary_key: boolean;
}

export interface DataModelForeignKey {
  columns: string[];
  references: {
    schema: string;
    table: string;
    columns: string[];
  };
}

export interface DataModelRelationship {
  source_resource: string;
  source_fields: string[];
  target_resource: string;
  target_fields: string[];
}

export interface DataModelResourceField {
  name: string;
  dataType: string;
  isNullable: boolean;
  description?: string;
  primary_key?: boolean;
  type_name?: string;
  typeName?: string;
  native_type?: string;
  nativeType?: string;
  jdbcTypeName?: string;
  column_size?: number;
  columnSize?: number;
  decimal_digits?: number;
  decimalDigits?: number;
  ordinal_position?: number;
  ordinalPosition?: number;
  default_value?: string | null;
  defaultValue?: string | null;
  is_autoincrement?: boolean;
  isAutoIncrement?: boolean;
  referenced_schema?: string;
  referenced_table?: string;
  referenced_column?: string;
  reference_schema?: string;
  reference_table?: string;
  reference_column?: string;
  foreign_key?: unknown;
  foreignKey?: unknown;
  references?: unknown;
  reference?: unknown;
  [key: string]: unknown;
}

export interface DataModelResourceServer {
  id?: string;
  name?: string;
  type?: string;
  connectionDetails?: Record<string, unknown>;
  additionalProperties?: Record<string, unknown>;
}

export interface DataModelResource {
  resourceID?: string;
  resourceName: string;
  server?: DataModelResourceServer | null;
  strategy?: string | null;
  resourceProperties?: Record<string, unknown>;
  fields: DataModelResourceField[];
}

export interface DataModelResourceGraph {
  resources: DataModelResource[];
  relationships?: DataModelRelationship[];
  source_server?: DataModelResourceServer | null;
}

export interface DataModelTable {
  schema: string;
  name: string;
  full_name: string;
  columns: DataModelColumn[];
  primary_key: string[];
  foreign_keys: DataModelForeignKey[];
}

export interface DataModelDefinition {
  dialect: ModelDialect;
  model_kind?: DataModelKind;
  source_kind?: 'ddl' | 'connection_extract' | 'import';
  source_customer_server_id?: number | null;
  resource_graph?: DataModelResourceGraph;
  tables: DataModelTable[];
}

export interface ModelSummary {
  id: string;
  name: string;
  description: string | null;
  dialect: ModelDialect;
  customer_server_id?: number | null;
  model_kind?: DataModelKind;
  validation_status: 'draft' | 'valid' | 'invalid';
  validation_error: string | null;
  field_metadata: DataModelField[];
  model_definition: DataModelDefinition;
  table_count: number;
  relationship_count: number;
  validated_at: string | null;
  created_at: string;
  updated_at: string;
}

export interface ModelDetail extends ModelSummary {
  ddl_text: string;
}

export interface ModelValidationResult {
  success: boolean;
  validation_status: 'valid' | 'invalid';
  validation_error?: string;
  validated_at?: string;
  field_metadata: DataModelField[];
  model_definition: DataModelDefinition;
  errors: string[];
}

function extractResources(modelDefinition: DataModelDefinition | undefined | null): DataModelResource[] | null {
  if (!modelDefinition) {
    return null;
  }
  if (modelDefinition.resource_graph?.resources) {
    return modelDefinition.resource_graph.resources;
  }
  return null;
}

function extractRelationships(modelDefinition: DataModelDefinition | undefined | null): DataModelRelationship[] | null {
  if (!modelDefinition) {
    return null;
  }
  if (modelDefinition.resource_graph?.relationships) {
    return modelDefinition.resource_graph.relationships;
  }
  return null;
}

function toModelSummary(
  id: string,
  timestamps: { created_at: string; updated_at: string },
  params: {
    name: string;
    description?: string;
    dialect: ModelDialect;
    customer_server_id?: number | null;
    validation_status: 'draft' | 'valid' | 'invalid';
    validation_error?: string | null;
    field_metadata: DataModelField[];
    model_definition: DataModelDefinition;
  }
): ModelSummary {
  const resources = extractResources(params.model_definition);
  const relationships = extractRelationships(params.model_definition);
  return {
    id,
    name: params.name,
    description: params.description ?? null,
    dialect: params.dialect,
    customer_server_id: params.customer_server_id ?? null,
    model_kind: resources ? 'dittoe_resource' : 'ddl',
    validation_status: params.validation_status,
    validation_error: params.validation_error ?? null,
    field_metadata: params.field_metadata,
    model_definition: params.model_definition,
    table_count: Array.isArray(params.model_definition.tables)
      ? params.model_definition.tables.length
      : resources?.length || 0,
    relationship_count: relationships?.length
      ?? params.model_definition.tables?.reduce((count, table) => count + (table.foreign_keys?.length || 0), 0)
      ?? 0,
    validated_at: params.validation_status === 'valid' ? timestamps.updated_at : null,
    created_at: timestamps.created_at,
    updated_at: timestamps.updated_at,
  };
}

const requireModelsFeature = () => {
  if (!MODELS_FEATURE_ENABLED) {
    throw new Error('Data Model operations are currently disabled.');
  }
};

export function useModels(enabled = MODELS_FEATURE_ENABLED) {
  return useSWR<ModelSummary[]>(
    enabled ? ['get_models', {}] : null,
    ([type, params]) =>
      sendQuery(null, { type, params }).then((res: unknown) =>
        unwrapArrayResponse<ModelSummary>(res, ['models', 'items'])
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );
}

export function useModel(modelId: string | null, enabled = MODELS_FEATURE_ENABLED) {
  return useSWR<ModelDetail | null>(
    enabled && modelId ? ['get_model', { id: modelId }] : null,
    ([type, params]) =>
      sendQuery(null, { type, params }).then((res: unknown) => {
        const data = unwrapResponse(res);
        return data && typeof data === 'object' ? (data as ModelDetail) : null;
      }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => toast.error(error.message),
    }
  );
}

export async function validateModelDdl(params: {
  dialect: ModelDialect;
  ddl_text: string;
}): Promise<ModelValidationResult> {
  requireModelsFeature();
  const response = await sendQuery(null, {
    type: 'validate_model_ddl',
    params,
  });
  return unwrapResponse(response) as ModelValidationResult;
}

export async function createModel(params: {
  name: string;
  description?: string;
  dialect: ModelDialect;
  customer_server_id?: number | null;
  ddl_text: string;
  validation_status: 'draft' | 'valid' | 'invalid';
  validation_error?: string | null;
  field_metadata: DataModelField[];
  model_definition: DataModelDefinition;
}, mutate: ScopedMutator) {
  requireModelsFeature();
  const response = await sendEvent(null, { type: 'create_model', params });
  const result = unwrapResponse(response) as { id?: string; created_at?: string; updated_at?: string };
  if (result?.id && result.created_at && result.updated_at) {
    const summary = toModelSummary(result.id, {
      created_at: result.created_at,
      updated_at: result.updated_at,
    }, params);
    await Promise.all([
      mutate(
        (key) => Array.isArray(key) && key[0] === 'get_models',
        (current: ModelSummary[] | undefined) => {
          const existing = Array.isArray(current) ? current.filter((model) => model.id !== summary.id) : [];
          return [summary, ...existing];
        },
        false
      ),
      mutate(
        (key) => Array.isArray(key) && key[0] === 'get_model' && key[1]?.id === result.id,
        { ...summary, ddl_text: params.ddl_text } satisfies ModelDetail,
        false
      ),
    ]);
  }
  await mutate((key) => Array.isArray(key) && key[0] === 'get_models');
  return result;
}

export async function updateModel(params: {
  id: string;
  name: string;
  description?: string;
  dialect: ModelDialect;
  customer_server_id?: number | null;
  ddl_text: string;
  validation_status: 'draft' | 'valid' | 'invalid';
  validation_error?: string | null;
  field_metadata: DataModelField[];
  model_definition: DataModelDefinition;
}, mutate: ScopedMutator) {
  requireModelsFeature();
  const response = await sendEvent(null, { type: 'update_model', params });
  await Promise.all([
    mutate((key) => Array.isArray(key) && key[0] === 'get_models'),
    mutate((key) => Array.isArray(key) && key[0] === 'get_model' && key[1]?.id === params.id),
  ]);
  return unwrapResponse(response);
}

export async function deleteModel(modelId: string, mutate: ScopedMutator) {
  requireModelsFeature();
  const response = await sendEvent(null, {
    type: 'delete_model',
    params: { id: modelId },
  });
  await Promise.all([
    mutate((key) => Array.isArray(key) && key[0] === 'get_models'),
    mutate((key) => Array.isArray(key) && key[0] === 'get_model' && key[1]?.id === modelId, null, false),
  ]);
  return unwrapResponse(response);
}
