import React, { useEffect, useMemo } from 'react';
import { toast } from 'sonner';
import {
  DittoeContractError,
  type DittoeConnectionRole,
} from '../dittoe/discoveryContract';
import { serverResourceDetailRefreshKey } from '../dittoe/detailRefresh';
import {
  dittoeCatalogState,
  dittoeResourceColumns,
} from '../dittoe/resourcePresentation';
import {
  applyDittoeFieldSelection,
  isDittoeWizardResource,
  resourceSelectionKey,
  toLegacyField,
  toWizardResource,
  type DittoeFieldSelectionMode,
} from '../dittoe/wizardDraft';
import getResourceFields from '../hooks/getResourceFields';
import {
  useDittoeResourceDiscovery,
  useDittoeResourceFields,
} from '../hooks/useDittoeResourceDiscovery';
import useServerResources from '../hooks/useServerResources';
import useServersStrategies from '../hooks/useServerStrategies';
import {
  hasBucketProperty,
  hasDatasetProperty,
  hasSchemaProperty,
} from '../lib/utils';
import { Field } from '../models/everyarrow/Field';
import { Resource } from '../models/everyarrow/Resource';
import { Server } from '../models/everyarrow/Server';
import ServerStrategy from '../models/everyarrow/ServerStrategy';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { buildServer } from '../utils';
import { applyResourceFieldSelection } from '../utils/resourceFieldSelection';
import OperationProgress from './OperationProgress';
import type { EveryArrowGridColumn } from './EveryArrowGrid';
import { EADataWindow } from './EADataWindow';
import Loader from './Loader';
import { ResourceFieldSelection } from './ResourceFieldSelection';

interface ServerResourcesProps {
  serverName: string | null;
  supportedServer: SupportedServer | null;
  serverConnectionDetails: Record<string, string>;
  serverResources: Resource[];
  updateServerResources: (
    resources: Resource[] | ((previous: Resource[]) => Resource[])
  ) => void;
  maxSelectableResources?: number;
  resourceType: 'source' | 'target';
  projectId?: string | undefined;
  customerServerId?: number | null | undefined;
  discoveryMode: 'legacy' | 'dittoe';
}

interface ResourceFieldsGridProps {
  resource: Resource;
  server: Server | null;
  selectedResource: Resource | undefined;
  projectId: string | undefined;
  role: DittoeConnectionRole;
  fieldsSupported: boolean;
  onSelectionChange: (fields: Field[], mode: DittoeFieldSelectionMode) => void;
}

function ResourceFieldsGrid({
  resource,
  server,
  selectedResource,
  projectId,
  role,
  fieldsSupported,
  onSelectionChange,
}: ResourceFieldsGridProps) {
  const isDiscovered = isDittoeWizardResource(resource);
  const legacy = getResourceFields(
    isDiscovered ? null : resource,
    isDiscovered ? null : server
  );
  const discovered = useDittoeResourceFields(
    isDiscovered && fieldsSupported ? projectId : undefined,
    role,
    isDiscovered && fieldsSupported ? resource.dittoe.reference : null
  );
  const fields = isDiscovered
    ? discovered.data?.fields.map(toLegacyField)
    : legacy.data;
  const error = isDiscovered ? discovered.error : legacy.error;
  const isLoading = isDiscovered
    ? discovered.isLoading || discovered.isValidating
    : legacy.isLoading || legacy.isValidating;

  if (isDiscovered && !fieldsSupported) {
    return (
      <div
        className="m-3 rounded-md border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800"
        role="status"
      >
        Field discovery is not supported for this connection and role.
      </div>
    );
  }
  if (isLoading) {
    return (
      <div className="flex items-center justify-center p-8">
        <Loader />
      </div>
    );
  }
  if (
    error instanceof DittoeContractError &&
    error.code === 'UNSUPPORTED_CAPABILITY'
  ) {
    return (
      <div
        className="m-3 rounded-md border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800"
        role="status"
      >
        Field discovery is not supported for this connection and role.
      </div>
    );
  }
  if (error) {
    return (
      <div
        className="m-3 rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700"
        role="alert"
      >
        Unable to load fields:{' '}
        {error instanceof Error
          ? error.message
          : 'An unexpected error occurred.'}
      </div>
    );
  }
  if (!fields || fields.length === 0) {
    return (
      <div className="p-4 text-sm text-gray-600" role="status">
        This resource has no discoverable fields.
      </div>
    );
  }

  return (
    <ResourceFieldSelection
      resource={resource}
      fields={fields}
      selectedResource={selectedResource}
      onSelectionChange={onSelectionChange}
    />
  );
}

const ServerResources: React.FC<ServerResourcesProps> = ({
  serverName,
  supportedServer,
  serverConnectionDetails,
  serverResources,
  updateServerResources,
  maxSelectableResources,
  resourceType,
  projectId,
  customerServerId,
  discoveryMode,
}) => {
  const role: DittoeConnectionRole =
    resourceType === 'source' ? 'SOURCE' : 'TARGET';
  const discoveryContextMissing =
    discoveryMode === 'dittoe' && (!projectId || !customerServerId);
  const discoveryEnabled =
    discoveryMode === 'dittoe' && !discoveryContextMissing;
  const server = useMemo<Server | null>(
    () =>
      supportedServer && serverName
        ? buildServer(supportedServer, serverName, {
            ...serverConnectionDetails,
          })
        : null,
    [serverConnectionDetails, serverName, supportedServer]
  );
  const legacy = useServerResources(discoveryMode === 'legacy' ? server : null);
  const discovery = useDittoeResourceDiscovery(
    discoveryEnabled ? projectId : undefined,
    discoveryEnabled ? customerServerId : null,
    role
  );
  const { data: serverStrategies, isLoading: isLoadingStrategies } =
    useServersStrategies();
  const strategyList = Array.isArray(serverStrategies) ? serverStrategies : [];

  const defaultStrategy = useMemo(() => {
    if (!supportedServer) return undefined;
    const strategyType = resourceType === 'source' ? 'read' : 'write';
    return strategyList.find(
      (strategy: ServerStrategy) =>
        strategy.supported_server_id === supportedServer.id &&
        strategy.is_default &&
        strategy.type === strategyType
    );
  }, [resourceType, strategyList, supportedServer]);

  const resources = useMemo<Resource[]>(() => {
    if (discoveryEnabled) {
      const discoveryData = discovery.data;
      if (!server || !discoveryData?.capabilities.resource_catalog) return [];
      return discoveryData.resources.map((resource) =>
        toWizardResource(
          resource,
          server,
          discoveryData.strategy.default_id,
          defaultStrategy?.path
        )
      );
    }
    return (legacy.data ?? []).map((resource) =>
      defaultStrategy
        ? { ...resource, strategy: defaultStrategy.path }
        : resource
    );
  }, [defaultStrategy, discovery.data, discoveryEnabled, legacy.data, server]);

  useEffect(() => {
    if (
      defaultStrategy &&
      serverResources.some(
        (resource) => resource.strategy !== defaultStrategy.path
      )
    ) {
      updateServerResources(
        serverResources.map((resource) => ({
          ...resource,
          strategy: defaultStrategy.path,
        }))
      );
    }
  }, [defaultStrategy, serverResources, updateServerResources]);

  const columns = useMemo<EveryArrowGridColumn<Resource>[]>(() => {
    if (discoveryEnabled && discovery.data) {
      return dittoeResourceColumns(discovery.data.presentation).map<
        EveryArrowGridColumn<Resource>
      >((column, index) =>
        index === 0
          ? {
              field: 'resourceName',
              title: column.title,
              minWidth: 220,
              frozen: true,
            }
          : {
              field: 'resourceProperties',
              title: column.title,
              minWidth: 160,
              renderCell: (resource) =>
                resource.resourceProperties[column.key] ?? '',
            }
      );
    }

    const result: EveryArrowGridColumn<Resource>[] = [
      { field: 'resourceName', title: 'Table', minWidth: 220, frozen: true },
    ];
    if (hasSchemaProperty(supportedServer?.name))
      result.push({
        field: 'resourceProperties',
        title: 'Schema',
        minWidth: 160,
        renderCell: (resource) => resource.resourceProperties.schema ?? '',
      });
    if (hasDatasetProperty(supportedServer?.name))
      result.push({
        field: 'resourceProperties',
        title: 'Dataset',
        minWidth: 160,
        renderCell: (resource) => resource.resourceProperties.dataset ?? '',
      });
    if (hasBucketProperty(supportedServer?.name))
      result.push({
        field: 'resourceProperties',
        title: 'Bucket',
        minWidth: 160,
        renderCell: (resource) => resource.resourceProperties.bucket ?? '',
      });
    return result;
  }, [discovery.data, discoveryEnabled, supportedServer?.name]);

  const handleMasterSelectionChange = (selectedResources: Resource[]) => {
    const selectedWithState = selectedResources.map(
      (resource) =>
        serverResources.find(
          (candidate) =>
            resourceSelectionKey(candidate) === resourceSelectionKey(resource)
        ) ?? resource
    );
    const boundedSelection = maxSelectableResources
      ? selectedWithState.slice(0, maxSelectableResources)
      : selectedWithState;
    if (boundedSelection.length !== selectedWithState.length) {
      toast.warning(
        `You can only select up to ${maxSelectableResources} resource(s).`
      );
    }
    updateServerResources(boundedSelection);
  };

  const updateResourceFields = (
    resource: Resource,
    fields: Field[],
    mode: DittoeFieldSelectionMode
  ) => {
    updateServerResources((previous) => {
      const addsResource =
        (mode === 'ALL' || fields.length > 0) &&
        !previous.some(
          (selected) =>
            resourceSelectionKey(selected) === resourceSelectionKey(resource)
        );
      if (
        addsResource &&
        maxSelectableResources !== undefined &&
        previous.length >= maxSelectableResources
      ) {
        toast.warning(
          `You can only select up to ${maxSelectableResources} resource(s).`
        );
        return previous;
      }
      return isDittoeWizardResource(resource)
        ? applyDittoeFieldSelection(
            previous,
            resource,
            fields,
            mode,
            defaultStrategy?.path
          )
        : applyResourceFieldSelection(
            previous,
            resource,
            fields,
            defaultStrategy?.path
          );
    });
  };

  const isLoading = discoveryEnabled
    ? discovery.isLoading || discovery.isValidating || isLoadingStrategies
    : legacy.isLoading || legacy.isValidating || isLoadingStrategies;
  const error = discoveryEnabled ? discovery.error : legacy.error;
  const heading = (
    <div className="text-center text-xl font-semibold text-gray-700">
      Server Resources: <span className="text-[#FF9935]">{serverName}</span>
    </div>
  );

  if (discoveryContextMissing) {
    return (
      <div className="flex flex-col gap-6 px-10">
        {heading}
        <div
          className="rounded-xl border border-red-200 bg-red-50 px-6 py-5 text-sm text-red-700"
          role="alert"
        >
          DITTOE resource discovery requires an active project and saved
          connection. Return to the connection step and select a project-scoped
          saved connection.
        </div>
      </div>
    );
  }

  if (isLoading)
    return (
      <div className="flex flex-col gap-6 px-10">
        {heading}
        <OperationProgress
          message={`Loading ${resourceType} resources...`}
        />
      </div>
    );
  if (
    error instanceof DittoeContractError &&
    error.code === 'UNSUPPORTED_CAPABILITY'
  )
    return (
      <div
        className="mx-10 rounded-xl border border-amber-200 bg-amber-50 px-6 py-5 text-sm text-amber-800"
        role="status"
      >
        Resource discovery is not supported for this connection and role.
      </div>
    );
  if (error)
    return (
      <div className="flex flex-col gap-6 px-10">
        {heading}
        <div
          className="rounded-xl border border-red-200 bg-red-50 px-6 py-5 text-sm text-red-700"
          role="alert"
        >
          <div className="font-semibold">Unable to load resources</div>
          <div className="mt-1 break-words">
            {error instanceof Error
              ? error.message
              : 'An unexpected error occurred while loading resources.'}
          </div>
        </div>
      </div>
    );
  if (
    discoveryEnabled &&
    discovery.data &&
    dittoeCatalogState(discovery.data) === 'UNSUPPORTED'
  )
    return (
      <div
        className="mx-10 rounded-xl border border-amber-200 bg-amber-50 px-6 py-5 text-sm text-amber-800"
        role="status"
      >
        Resource discovery is not supported for this connection and role.
      </div>
    );
  if (resources.length === 0)
    return (
      <div
        className="mx-10 rounded-xl border border-gray-200 bg-white px-6 py-5 text-sm text-gray-700"
        role="status"
      >
        No resources were returned for this connection.
      </div>
    );

  return (
    <div className="flex flex-col gap-6 px-10">
      {heading}
      <EADataWindow
        fillViewport={false}
        ariaLabel={`${resourceType} server resources`}
        data={resources}
        columns={columns}
        getRowId={resourceSelectionKey}
        selection="multiple"
        showSelectionColumn
        selectedRowIds={serverResources.map(resourceSelectionKey)}
        searchable
        pagination={{ pageSize: 100, pageSizes: [25, 50, 100] }}
        responsive="scroll"
        onSelectionChange={handleMasterSelectionChange}
        renderDetail={(resource) => (
          <ResourceFieldsGrid
            resource={resource}
            server={server}
            selectedResource={serverResources.find(
              (selected) =>
                resourceSelectionKey(selected) ===
                resourceSelectionKey(resource)
            )}
            projectId={projectId}
            role={role}
            fieldsSupported={
              discovery.data?.capabilities.resource_fields ?? true
            }
            onSelectionChange={(fields, mode) =>
              updateResourceFields(resource, fields, mode)
            }
          />
        )}
        detailLabel="Fields"
        detailRefreshKey={serverResourceDetailRefreshKey(serverResources)}
      />
    </div>
  );
};

export default React.memo(ServerResources);
