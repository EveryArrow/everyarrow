import { plannedFoundryFunctions } from './TemplatePages/everyarrow/Foundry/resourceFunctionCapabilities';
import { ServiceOptions } from './TemplatePages/everyarrow/Foundry/ServiceOptions';
import { resourceRelationships } from './TemplatePages/everyarrow/Foundry/servicePlan';
import {
  FUNCTION_META,
  supportedFoundryFunctions,
} from './TemplatePages/everyarrow/Foundry/resourceFunctionCapabilities';
export { supportedFoundryFunctions } from './TemplatePages/everyarrow/Foundry/resourceFunctionCapabilities';
import { SoftDeleteColumnSelectors } from './TemplatePages/everyarrow/Foundry/SoftDeleteColumnSelectors';
import React, { useCallback, useEffect, useMemo, useRef } from 'react';
import {
  deletionColumnOptions,
  type SoftDeleteColumns,
} from './TemplatePages/everyarrow/Foundry/softDeleteConfiguration';
import { Resource } from '../models/everyarrow/Resource';
import {
  useFoundryServerResources,
  useFoundryResourceFields,
} from '../hooks/useFoundryConsole';
import { buildServer } from '../utils';
import { Server } from '../models/everyarrow/Server';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { Field } from '../models/everyarrow/Field';
import { toast } from 'sonner';
import Loader from './Loader';
import {
  hasDatasetProperty,
  hasSchemaProperty,
  hasBucketProperty,
} from '../lib/utils';
import useServersStrategies from '../hooks/useServerStrategies';
import ServerStrategy from '../models/everyarrow/ServerStrategy';
import {
  type EveryArrowGridColumn,
  type EveryArrowGridHandle,
} from './EveryArrowGrid';
import { EADataWindow } from './EADataWindow';
import {
  FunctionType,
  ALL_FUNCTIONS,
} from './TemplatePages/everyarrow/Foundry/functionTypes';

const EMPTY_OWNED_TABLES: Record<string, string> = {};

// Function metadata

export function foundryResourceKey(
  resource: Pick<Resource, 'resourceName' | 'resourceProperties'>
) {
  const schema = resource.resourceProperties?.schema?.trim();
  return schema ? `${schema}.${resource.resourceName}` : resource.resourceName;
}

function splitMetadataList(value: string | undefined) {
  return (
    value
      ?.split(',')
      .map((item) => item.trim())
      .filter(Boolean) ?? []
  );
}

function detectConstraints(
  fields: Field[] | unknown,
  resourceProperties: Record<string, string>
) {
  let arr: Field[] = [];
  if (Array.isArray(fields)) {
    arr = fields;
  } else if (
    fields &&
    typeof fields === 'object' &&
    Array.isArray((fields as { data?: unknown }).data)
  ) {
    arr = (fields as { data: Field[] }).data;
  }
  const primaryKeys = splitMetadataList(resourceProperties.primaryKeys);
  const foreignKeys = splitMetadataList(resourceProperties.foreignKeys);
  if (resourceProperties.constraintMetadata === 'jdbc') {
    return {
      hasPk: primaryKeys.length > 0,
      hasFk: foreignKeys.length > 0,
      pkField: primaryKeys.join(', '),
    };
  }

  const pkField = arr.find((f) => f.primary_key === true)?.name;

  const hasPk = !!pkField;
  const hasFk = arr.some(
    (f) =>
      f.foreign_key != null ||
      f.foreignKey != null ||
      f.references != null ||
      f.reference != null ||
      !!f.referenced_table ||
      !!f.reference_table
  );
  return { hasPk, hasFk, pkField };
}

export interface FunctionConfig {
  softDeleteColumns?: Record<string, SoftDeleteColumns>;
  onSoftDeleteChange?: (table: string, columns: SoftDeleteColumns) => void;
  globalFunctions: FunctionType[];
  tableFunctionOverrides: Record<string, FunctionType[]>;
  onTableFunctionsChange: (tableName: string, fns: FunctionType[]) => void;
}

interface ServerResourcesProps {
  serverName: string | null;
  supportedServer: SupportedServer | null;
  serverConnectionDetails: Record<string, string>;
  customerServerId?: number | null;
  serverResources: Resource[];
  updateServerResources: (
    resources: Resource[] | ((prev: Resource[]) => Resource[])
  ) => void;
  maxSelectableResources?: number;
  resourceType: 'source' | 'target';
  functionConfig?: FunctionConfig;
  active?: boolean;
  unavailableTables?: Record<string, string>;
}

interface FoundryResourceRow extends Resource {
  availabilityOrder: number;
  schemaName: string;
  datasetName: string;
  bucketName: string;
  apiFunctions: string;
}

const getFoundryResourceRowId = (resource: FoundryResourceRow) =>
  resource.resourceID;

interface ResourceFunctionDetailProps {
  resource: Resource;
  server: Server | null;
  functionConfig: FunctionConfig;
  customerServerId?: number | null;
}

const stopGridRowInteraction = (event: React.SyntheticEvent) => {
  event.stopPropagation();
};

export const ResourceFunctionDetail: React.FC<ResourceFunctionDetailProps> = ({
  resource,
  server,
  customerServerId,
  functionConfig,
}) => {
  const resourceKey = foundryResourceKey(resource);
  const hasEmbeddedFields =
    Array.isArray(resource.fields) && resource.fields.length > 0;
  const { data: fetchedFields, isLoading: fieldsLoading } =
    useFoundryResourceFields(
      hasEmbeddedFields ? null : resource,
      hasEmbeddedFields ? null : server,
      customerServerId
    );

  const fields = hasEmbeddedFields ? resource.fields : fetchedFields;
  const constraints = useMemo(
    () =>
      fields ? detectConstraints(fields, resource.resourceProperties) : null,
    [fields, resource.resourceProperties]
  );
  const configured =
    functionConfig.tableFunctionOverrides[resourceKey] ??
    functionConfig.globalFunctions;
  const effective = plannedFoundryFunctions(resource, configured);
  const columnOptions = deletionColumnOptions(
    Array.isArray(fields) ? fields : [],
    splitMetadataList(resource.resourceProperties.primaryKeys)
  );
  const deletionColumns = functionConfig.softDeleteColumns?.[resourceKey] ?? {
    deleted_column: '',
    deleted_at_column: '',
  };
  const available = supportedFoundryFunctions(resource, ALL_FUNCTIONS).filter(
    (fn) => {
      const requirement = FUNCTION_META[fn].requires;
      return (
        (requirement !== 'pk' || constraints?.hasPk !== false) &&
        (requirement !== 'fk' || constraints?.hasFk !== false)
      );
    }
  );

  return (
    <div
      onClick={stopGridRowInteraction}
      onMouseDown={stopGridRowInteraction}
      onPointerDown={stopGridRowInteraction}
    >
      {fieldsLoading ? (
        <Loader />
      ) : (
        <ServiceOptions
          available={available}
          selected={effective}
          relationships={resourceRelationships(
            resource.resourceProperties.relationships
          )}
          onChange={(functions) =>
            functionConfig.onTableFunctionsChange(resourceKey, functions)
          }
          softDeleteControls={
            <SoftDeleteColumnSelectors
              options={columnOptions}
              value={deletionColumns}
              onChange={(columns) =>
                functionConfig.onSoftDeleteChange?.(resourceKey, columns)
              }
            />
          }
        />
      )}
    </div>
  );
};
const ServerResources: React.FC<ServerResourcesProps> = ({
  serverName,
  supportedServer,
  serverConnectionDetails,
  customerServerId,
  serverResources,
  updateServerResources,
  maxSelectableResources,
  resourceType,
  functionConfig,
  active = true,
  unavailableTables = EMPTY_OWNED_TABLES,
}) => {
  const isResourceSelectable = useCallback(
    (resource: Resource) =>
      !resource.resourceProperties.foundryOwner &&
      !unavailableTables[foundryResourceKey(resource)],
    [unavailableTables]
  );
  useEffect(() => {
    const available = serverResources.filter(isResourceSelectable);
    if (available.length !== serverResources.length)
      updateServerResources(available);
  }, [serverResources, isResourceSelectable, updateServerResources]);
  const hasFunctionConfig = functionConfig !== undefined;
  const functionConfigRef = useRef(functionConfig);
  functionConfigRef.current = functionConfig;
  const shouldFetch = supportedServer && serverName;

  const server: Server | null = shouldFetch
    ? buildServer(supportedServer, serverName, serverConnectionDetails)
    : null;

  const {
    data: resources,
    error,
    isLoading: isLoadingResources,
  } = useFoundryServerResources(server, customerServerId);
  const { data: serverStrategies, isLoading: isLoadingStrategies } =
    useServersStrategies();
  const strategyList = Array.isArray(serverStrategies) ? serverStrategies : [];

  const isLoading = isLoadingResources || isLoadingStrategies;

  // Apply default strategy to resources BEFORE rendering in grid
  const resourcesWithStrategy = useMemo(() => {
    if (!resources || !supportedServer) {
      return resources || [];
    }

    const strategyType = resourceType === 'source' ? 'read' : 'write';
    const defaultStrategy = strategyList.find(
      (strategy: ServerStrategy) =>
        strategy.supported_server_id === supportedServer.id &&
        strategy.is_default &&
        strategy.type === strategyType
    );

    if (!defaultStrategy) {
      return resources;
    }

    return resources.map((resource) => ({
      ...resource,
      strategy: defaultStrategy.path,
    }));
  }, [resources, strategyList, supportedServer, resourceType]);

  // Update selected resources with strategy when they change
  useEffect(() => {
    if (serverResources.length > 0 && supportedServer) {
      const strategyType = resourceType === 'source' ? 'read' : 'write';
      const defaultStrategy = strategyList.find(
        (strategy: ServerStrategy) =>
          strategy.supported_server_id === supportedServer.id &&
          strategy.is_default &&
          strategy.type === strategyType
      );

      if (defaultStrategy) {
        const needsUpdate = serverResources.some(
          (resource) => resource.strategy !== defaultStrategy.path
        );

        if (needsUpdate) {
          const updatedServerResources = serverResources.map((resource) => ({
            ...resource,
            strategy: defaultStrategy.path,
          }));
          updateServerResources(updatedServerResources);
        }
      }
    }
  }, [serverResources, strategyList, supportedServer, resourceType]);

  const gridRef = useRef<EveryArrowGridHandle>(null);
  const gridRows = useMemo<FoundryResourceRow[]>(
    () =>
      resourcesWithStrategy.map((resource) => ({
        ...resource,
        availabilityOrder: isResourceSelectable(resource) ? 0 : 1,
        schemaName: resource.resourceProperties.schema ?? '',
        datasetName: resource.resourceProperties.dataset ?? '',
        bucketName: resource.resourceProperties.bucket ?? '',
        apiFunctions: '',
      })),
    [resourcesWithStrategy, isResourceSelectable]
  );

  useEffect(() => {
    if (!hasFunctionConfig) return undefined;
    const frame = window.requestAnimationFrame(() =>
      gridRef.current?.refreshContent()
    );
    return () => window.cancelAnimationFrame(frame);
  }, [functionConfig, hasFunctionConfig]);

  useEffect(() => {
    if (!active) return undefined;
    const frame = window.requestAnimationFrame(() => gridRef.current?.redraw());
    return () => window.cancelAnimationFrame(frame);
  }, [active]);

  const handleMasterSelectionChange = (rows: FoundryResourceRow[]) => {
    const selectedIds = new Set(rows.map((row) => row.resourceID));
    let selectedResources = resourcesWithStrategy.filter(
      (resource) =>
        selectedIds.has(resource.resourceID) && isResourceSelectable(resource)
    );

    if (supportedServer) {
      const strategyType = resourceType === 'source' ? 'read' : 'write';
      const defaultStrategy = strategyList.find(
        (strategy: ServerStrategy) =>
          strategy.supported_server_id === supportedServer.id &&
          strategy.is_default &&
          strategy.type === strategyType
      );

      if (defaultStrategy) {
        selectedResources = selectedResources.map((resource) => ({
          ...resource,
          strategy: defaultStrategy.path,
        }));
      }
    }

    if (
      maxSelectableResources &&
      selectedResources.length > maxSelectableResources
    ) {
      toast.warning(
        `You can only select up to ${maxSelectableResources} resource(s).`
      );
      updateServerResources(selectedResources.slice(0, maxSelectableResources));
    } else {
      updateServerResources(selectedResources);
    }
  };

  const columns = useMemo<EveryArrowGridColumn<FoundryResourceRow>[]>(() => {
    const result: EveryArrowGridColumn<FoundryResourceRow>[] = [
      { field: 'availabilityOrder', title: 'Availability', type: 'number', visible: false, filterable: false },
      {
        field: 'resourceName',
        title: 'Table',
        minWidth: 220,
        frozen: true,
        renderCell: (resource) => (
          <span>
            {resource.resourceName}
            {(resource.resourceProperties.foundryOwner ||
              unavailableTables[foundryResourceKey(resource)]) && (
              <span className="ml-2 text-xs text-slate-500">
                Assigned to{' '}
                {resource.resourceProperties.foundryOwner ||
                  unavailableTables[foundryResourceKey(resource)]}
              </span>
            )}
          </span>
        ),
      },
    ];
    if (hasSchemaProperty(supportedServer?.name)) {
      result.push({ field: 'schemaName', title: 'Schema', minWidth: 160 });
    }
    if (hasDatasetProperty(supportedServer?.name)) {
      result.push({ field: 'datasetName', title: 'Dataset', minWidth: 160 });
    }
    if (hasBucketProperty(supportedServer?.name)) {
      result.push({ field: 'bucketName', title: 'Bucket', minWidth: 160 });
    }
    if (hasFunctionConfig) {
      result.push({
        field: 'apiFunctions',
        title: 'API Functions',
        width: 140,
        align: 'center',
        sortable: false,
        filterable: false,
        renderCell: (resource) => {
          const currentFunctionConfig = functionConfigRef.current;
          if (!currentFunctionConfig) return null;
          const key = foundryResourceKey(resource);
          const configured =
            currentFunctionConfig.tableFunctionOverrides[key] ??
            currentFunctionConfig.globalFunctions;
          const effective = plannedFoundryFunctions(resource, configured);
          const isOverridden =
            currentFunctionConfig.tableFunctionOverrides[key] !== undefined;
          const isCustom =
            isOverridden || effective.length < ALL_FUNCTIONS.length;
          return (
            <button
              type="button"
              onClick={(event) => {
                event.stopPropagation();
                gridRef.current?.toggleDetail(resource.resourceID);
              }}
              className={`inline-flex items-center gap-1 rounded border px-2 py-0.5 text-xs font-medium transition-colors ${
                isOverridden
                  ? 'border-[#FF9935] bg-[#FF9935] text-white hover:bg-[#e8882e]'
                  : isCustom
                    ? 'border-[#FF9935]/40 bg-[#FF9935]/15 text-[#cc7a28] hover:bg-[#FF9935]/25'
                    : 'border-gray-200 bg-white text-gray-500 hover:border-[#FF9935]/50 hover:text-[#cc7a28]'
              }`}
            >
              {effective.length}/{ALL_FUNCTIONS.length}
              {isOverridden ? (
                <span className="ml-0.5 text-[10px] opacity-80">✦</span>
              ) : null}
            </button>
          );
        },
      });
    }
    return result;
  }, [hasFunctionConfig, supportedServer?.name, unavailableTables]);

  if (isLoading) {
    return (
      <div className="flex flex-col gap-6 px-10">
        <div className="text-center text-xl font-semibold text-gray-700">
          Server Resources: <span className="text-[#FF9935]">{serverName}</span>
        </div>
        <div role="status">
          <Loader />
          <p>Loading tables...</p>
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className="flex flex-col gap-6 px-10">
        <div className="text-center text-xl font-semibold text-gray-700">
          Server Resources: <span className="text-[#FF9935]">{serverName}</span>
        </div>
        <div className="rounded-xl border border-red-200 bg-red-50 px-6 py-5 text-sm text-red-700">
          <div className="font-semibold">Unable to load resources</div>
          <div className="mt-1 break-words">
            {error instanceof Error
              ? error.message
              : 'An unexpected error occurred while loading resources.'}
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-6 px-10">
      {/* Selected Source Display */}
      <div className="text-center text-xl font-semibold text-gray-700">
        Server Resources: <span className="text-[#FF9935]">{serverName}</span>
      </div>

      <p role="status" className="text-sm text-slate-600">
        {serverResources.length} tables selected. Tables assigned to another API surface are unavailable.
      </p>
      {/* Last sorter has priority: available first, then alphabetical schema/table. */}
      <EADataWindow
        className="foundry-server-resources-grid"
        fillViewport={false}
        ref={gridRef}
        ariaLabel="Foundry server resources"
        data={gridRows}
        columns={columns}
        initialSort={
          hasSchemaProperty(supportedServer?.name)
            ? [
                { field: 'resourceName', direction: 'asc' },
                { field: 'schemaName', direction: 'asc' },
                { field: 'availabilityOrder', direction: 'asc' },
              ]
            : [{ field: 'resourceName', direction: 'asc' }, { field: 'availabilityOrder', direction: 'asc' }]
        }
        getRowId={getFoundryResourceRowId}
        selection="multiple"
        isRowSelectable={isResourceSelectable}
        showSelectionColumn
        selectedRowIds={serverResources.map((item) => item.resourceID)}
        searchable
        pagination={{ pageSize: 100, pageSizes: [25, 50, 100] }}
        responsive="scroll"
        onSelectionChange={handleMasterSelectionChange}
        renderDetail={
          functionConfig
            ? (resource) => (
                <ResourceFunctionDetail
                  resource={resource}
                  server={server}
                  customerServerId={customerServerId ?? null}
                  functionConfig={functionConfig}
                />
              )
            : undefined
        }
      />
    </div>
  );
};

export default React.memo(ServerResources);
