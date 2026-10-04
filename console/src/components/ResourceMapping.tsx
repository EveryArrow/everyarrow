import React, { useState, useEffect } from 'react';
import OrchestrationNameInput from './OrchestrationNameInput';
import { Resource } from '../models/everyarrow/Resource';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { Server } from '../models/everyarrow/Server';
import { buildServer } from '../utils';
import useServerResources from '../hooks/useServerResources';
import { toast } from 'sonner';
import OperationProgress from './OperationProgress';
import {
  canCreateSyntheticTarget,
  hasSchemaProperty,
  hasDatasetProperty,
  hasBucketProperty,
} from '../lib/utils';

// Export validation function for use in wizard
export const validateResourceMappings = (
  mappings: ResourceMapping[],
  targetServerType?: string | null
) => {
  if (
    hasDatasetProperty(targetServerType) &&
    mappings.some((mapping) => !mapping.targetSchema?.trim())
  ) {
    return {
      valid: false,
      message: 'Enter the target BigQuery dataset before continuing.',
    };
  }

  const emptyTargetResources = mappings.filter(
    (mapping) => !mapping.targetResourceName
  );

  if (emptyTargetResources.length > 0) {
    // Get the names of source resources with missing targets
    const missingTargetNames = emptyTargetResources
      .map((m) => m.sourceResourceName)
      .join(', ');
    return {
      valid: false,
      message: `Please select target resources for: ${missingTargetNames}`,
    };
  }

  return { valid: true, message: '' };
};

export const validateOrchestrationMappingsForSubmit = (
  mappings: ResourceMapping[],
  targetServerType: string | undefined | null,
  orchestrationName: string
) => {
  if (mappings.length === 0) {
    return { valid: false, message: 'Please map at least one resource.' };
  }
  if (!orchestrationName.trim()) {
    return {
      valid: false,
      message: 'Please enter an orchestration name.',
    };
  }

  const resourceValidation = validateResourceMappings(
    mappings,
    targetServerType
  );
  if (!resourceValidation.valid) return resourceValidation;

  if (mappings.some((mapping) => !mapping.pipelineName?.trim())) {
    return {
      valid: false,
      message: 'Please provide names for all pipelines.',
    };
  }

  return { valid: true, message: '' };
};

const buildDefaultPipelineName = (
  sourceServerName: string | null,
  sourceResourceName: string,
  targetServerName: string | null,
  targetResourceName?: string | null
) => {
  const sourcePrefix = sourceServerName?.trim() || 'Source';
  const targetPrefix = targetServerName?.trim() || 'Target';
  const targetResourceLabel = targetResourceName?.trim();

  if (!targetResourceLabel) {
    return `${sourcePrefix}-${sourceResourceName} Pipeline`;
  }

  return `${sourcePrefix}-${sourceResourceName} to ${targetPrefix}-${targetResourceLabel} Pipeline`;
};

const shouldFetchTargetResources = (
  targetServerType: string | undefined | null
) =>
  hasSchemaProperty(targetServerType) ||
  hasDatasetProperty(targetServerType) ||
  !canCreateSyntheticTarget(targetServerType);

const buildSyntheticTargetName = (
  sourceResourceName: string,
  targetServerType: string | undefined | null,
  targetServerConnectionDetails: Record<string, string>
) => {
  const sourceFileName =
    sourceResourceName.split(/[\\/]/).pop() || sourceResourceName;

  if (hasDatasetProperty(targetServerType)) {
    return sourceFileName.replace(/\.[^/.]+$/, '');
  }

  if (hasBucketProperty(targetServerType)) {
    const targetFileName = /\.[^/.]+$/.test(sourceFileName)
      ? sourceFileName
      : `${sourceFileName}.csv`;
    const prefix = targetServerConnectionDetails.s3Prefix
      ?.trim()
      .replace(/^\/+|\/+$/g, '');
    return prefix ? `${prefix}/${targetFileName}` : targetFileName;
  }

  return sourceResourceName;
};

// Helper function to create initial resource mappings with auto-matching
export const createInitialResourceMappings = (
  sourceServerResources: Resource[],
  targetServerResources: Resource[],
  sourceServerName: string | null,
  targetServerName: string | null,
  sourceServerType: string | undefined | null,
  targetServerType: string | undefined | null,
  targetServerConnectionDetails: Record<string, string> = {}
): ResourceMapping[] => {
  return sourceServerResources.map((resource) => {
    const sourceName = resource.resourceName.toLowerCase().trim();

    let matchingTarget = targetServerResources.find((target) => {
      const targetName = target.resourceName.toLowerCase().trim();
      return targetName === sourceName;
    });

    if (!matchingTarget) {
      const trimmedSourceName = sourceName.replace(/\.[^/.]+$/, '');
      matchingTarget = targetServerResources.find((target) => {
        const trimmedTargetName = target.resourceName
          .toLowerCase()
          .trim()
          .replace(/\.[^/.]+$/, '');
        return trimmedSourceName === trimmedTargetName;
      });
    }

    let sourceSchema = '';
    let targetSchema = '';

    if (hasSchemaProperty(sourceServerType)) {
      sourceSchema = resource.resourceProperties?.schema || '';
    } else if (hasDatasetProperty(sourceServerType)) {
      sourceSchema = resource.resourceProperties?.dataset || '';
    } else if (hasBucketProperty(sourceServerType)) {
      sourceSchema = resource.resourceProperties?.bucket || '';
    }

    if (matchingTarget) {
      if (hasSchemaProperty(targetServerType)) {
        targetSchema = matchingTarget?.resourceProperties?.schema || '';
      } else if (hasDatasetProperty(targetServerType)) {
        targetSchema = matchingTarget?.resourceProperties?.dataset || '';
      } else if (hasBucketProperty(targetServerType)) {
        targetSchema = matchingTarget?.resourceProperties?.bucket || '';
      }

      return {
        sourceResourceId: String(resource.resourceID),
        sourceResourceName: resource.resourceName,
        sourceSchema,
        targetResourceId: String(matchingTarget.resourceID),
        targetResourceName: matchingTarget.resourceName,
        targetSchema,
        pipelineName: buildDefaultPipelineName(
          sourceServerName,
          resource.resourceName,
          targetServerName,
          matchingTarget.resourceName
        ),
      };
    }

    if (canCreateSyntheticTarget(targetServerType)) {
      const syntheticTargetName = buildSyntheticTargetName(
        resource.resourceName,
        targetServerType,
        targetServerConnectionDetails
      );

      return {
        sourceResourceId: String(resource.resourceID),
        sourceResourceName: resource.resourceName,
        targetResourceId: '',
        targetResourceName: syntheticTargetName,
        sourceSchema,
        targetSchema: hasSchemaProperty(targetServerType)
          ? targetServerConnectionDetails.schema?.trim() || sourceSchema
          : hasDatasetProperty(targetServerType)
            ? targetServerConnectionDetails.dataset?.trim() || ''
            : '',
        pipelineName: buildDefaultPipelineName(
          sourceServerName,
          resource.resourceName,
          targetServerName,
          syntheticTargetName
        ),
      };
    }

    return {
      sourceResourceId: String(resource.resourceID),
      sourceResourceName: resource.resourceName,
      targetResourceId: '',
      targetResourceName: '',
      sourceSchema,
      targetSchema,
      pipelineName: buildDefaultPipelineName(
        sourceServerName,
        resource.resourceName,
        targetServerName
      ),
    };
  });
};

export interface ResourceMapping {
  sourceResourceId: string;
  sourceResourceName: string;
  sourceSchema: string;
  targetResourceId: string;
  targetResourceName: string;
  targetSchema: string;
  pipelineName: string;
}

interface ResourceMappingProps {
  // Source server details
  sourceServerResources: Resource[];
  sourceServerName: string | null;
  sourceSupportedServer: SupportedServer | null;

  // Target server details
  targetServerName: string | null;
  targetSupportedServer: SupportedServer | null;
  targetServerConnectionDetails: Record<string, string>;
  targetServerResources: Resource[];

  // Resource mappings
  updateResourceMappings: (
    mappings:
      | ResourceMapping[]
      | ((prev: ResourceMapping[]) => ResourceMapping[])
  ) => void;

  // Target server resources update function
  updateTargetServerResources: (
    resources: Resource[] | ((prev: Resource[]) => Resource[])
  ) => void;

  showOrchestrationName?: boolean;
}

const ResourceMapping: React.FC<ResourceMappingProps> = ({
  sourceServerResources,
  sourceServerName,
  targetServerName,
  sourceSupportedServer,
  targetSupportedServer,
  targetServerConnectionDetails,
  targetServerResources,
  updateResourceMappings,
  updateTargetServerResources,
  showOrchestrationName = true,
}) => {
  const [isLoading, setIsLoading] = useState(true);
  const [mappingData, setMappingData] = useState<ResourceMapping[]>([]);
  const [targetDataset, setTargetDataset] = useState(
    targetServerConnectionDetails.dataset?.trim() || ''
  );

  const sourceServerType = sourceSupportedServer?.name;
  const targetServerType = targetSupportedServer?.name;

  const targetServer: Server | null =
    targetSupportedServer &&
    targetServerName &&
    shouldFetchTargetResources(targetServerType)
      ? buildServer(
          targetSupportedServer,
          targetServerName,
          targetServerConnectionDetails
        )
      : null;

  // Fetch target server resources
  const { data: targetResourcesData, error: targetResourcesError } =
    useServerResources(targetServer);

  // Initialize mapping data when resources are loaded
  useEffect(() => {
    if (!shouldFetchTargetResources(targetServerType)) {
      updateTargetServerResources([]);
      setIsLoading(false);
      return;
    }

    if (targetResourcesData) {
      updateTargetServerResources(targetResourcesData); // Update store
      setIsLoading(false);
    }

    if (targetResourcesError) {
      toast.error(
        `Error loading target resources: ${targetResourcesError.message}`
      );
      setIsLoading(false);
    }
  }, [
    targetResourcesData,
    targetResourcesError,
    targetServerType,
    updateTargetServerResources,
  ]);

  // Validate current resource mappings
  const validateCurrentMappings = (
    mappings: ResourceMapping[] = mappingData
  ) => {
    const result = validateResourceMappings(mappings, targetServerType);
    if (!result.valid) {
      toast.error(result.message);
      return false;
    }
    return true;
  };

  const syncMappingsFromGridRow = (rowData: ResourceMapping) => {
    const updatedMappings = mappingData.map((mapping) =>
      mapping.sourceResourceId === rowData.sourceResourceId
        ? {
            ...mapping,
            ...rowData,
          }
        : mapping
    );

    setMappingData(updatedMappings);
    updateResourceMappings(updatedMappings);
    validateCurrentMappings(updatedMappings);
  };

  const updateMapping = (
    sourceResourceId: string,
    changes: Partial<ResourceMapping>
  ) => {
    const row = mappingData.find(
      (mapping) => mapping.sourceResourceId === sourceResourceId
    );
    if (row) syncMappingsFromGridRow({ ...row, ...changes });
  };

  const updateTargetResource = (
    row: ResourceMapping,
    targetResourceId: string
  ) => {
    const targetResource = targetServerResources.find(
      (resource) => String(resource.resourceID) === targetResourceId
    );
    const targetResourceName = targetResource
      ? targetResource.resourceName
      : canCreateSyntheticTarget(targetServerType)
        ? buildSyntheticTargetName(
            row.sourceResourceName,
            targetServerType,
            targetServerConnectionDetails
          )
        : '';
    const targetSchema = targetResource
      ? hasSchemaProperty(targetServerType)
        ? targetResource.resourceProperties?.schema || ''
        : hasDatasetProperty(targetServerType)
          ? targetResource.resourceProperties?.dataset || ''
          : hasBucketProperty(targetServerType)
            ? targetResource.resourceProperties?.bucket || ''
            : ''
      : hasSchemaProperty(targetServerType)
        ? targetServerConnectionDetails.schema?.trim() || row.sourceSchema || ''
        : hasDatasetProperty(targetServerType)
          ? targetServerConnectionDetails.dataset?.trim() || ''
          : '';

    updateMapping(row.sourceResourceId, {
      targetResourceId,
      targetResourceName,
      targetSchema,
      pipelineName: buildDefaultPipelineName(
        sourceServerName,
        row.sourceResourceName,
        targetServerName,
        targetResourceName
      ),
    });
  };

  // Initialize mapping data from source resources
  useEffect(() => {
    if (sourceServerResources.length > 0) {
      // Create mappings with auto-matching using the extracted function
      const initialMappings = createInitialResourceMappings(
        sourceServerResources,
        targetServerResources,
        sourceServerName,
        targetServerName,
        sourceServerType,
        targetServerType,
        {
          ...targetServerConnectionDetails,
          ...(targetDataset ? { dataset: targetDataset } : {}),
        }
      );

      setMappingData(initialMappings);
      updateResourceMappings(initialMappings);
    }
  }, [
    sourceServerResources,
    targetServerResources,
    sourceServerName,
    targetServerName,
    sourceServerType,
    targetServerType,
    targetServerConnectionDetails,
    targetDataset,
    updateResourceMappings,
  ]);

  if (isLoading) {
    return (
      <div className="flex flex-col gap-6 px-10">
        <div className="text-center text-xl font-semibold text-gray-700">
          Map Source Resources to Target Resources
        </div>
        <OperationProgress message="Loading target resources for mapping..." />
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-6 px-10">
      <div className="text-center text-xl font-semibold text-gray-700">
        Map Source Resources to Target Resources
      </div>

      <div className="text-sm text-gray-600 text-center">
        Source resources have been automatically mapped to target resources
        where possible based on matching names and schemas. Please review and
        complete any missing mappings.
      </div>

      {canCreateSyntheticTarget(targetServerType) && (
        <div className="rounded-md border border-blue-200 bg-blue-50 px-4 py-3 text-sm text-blue-900">
          A new target resource may be defined here when no matching one exists.
          DITTOE creates the physical target on the first pipeline execution.
        </div>
      )}

      {showOrchestrationName && <OrchestrationNameInput />}

      {hasDatasetProperty(targetServerType) && (
        <label className="flex flex-col gap-2 text-sm text-gray-700">
          <span className="font-medium">Target BigQuery dataset</span>
          <input
            aria-label="Target BigQuery dataset"
            className="rounded-md border border-gray-300 bg-white px-3 py-2 text-gray-900"
            value={targetDataset}
            placeholder="for example, everyarrow_demo_<release_version>"
            onChange={(event) => setTargetDataset(event.target.value.trim())}
          />
          <span className="text-xs text-gray-500">
            Use the dataset provisioned for this release. It belongs to these
            target resources; it is not a connection credential.
          </span>
        </label>
      )}

      <div className="overflow-x-auto rounded-md border border-slate-300">
        <table className="w-full min-w-[900px] border-collapse text-left text-sm">
          <thead className="bg-slate-100">
            <tr>
              <th className="border-b px-3 py-2">Source Resource</th>
              {(hasSchemaProperty(sourceServerType) ||
                hasDatasetProperty(sourceServerType) ||
                hasBucketProperty(sourceServerType)) && (
                <th className="border-b px-3 py-2">Source Location</th>
              )}
              <th className="border-b px-3 py-2">Target Resource</th>
              {(hasSchemaProperty(targetServerType) ||
                hasDatasetProperty(targetServerType) ||
                hasBucketProperty(targetServerType)) && (
                <th className="border-b px-3 py-2">Target Location</th>
              )}
              <th className="border-b px-3 py-2">Pipeline Name</th>
            </tr>
          </thead>
          <tbody>
            {mappingData.map((row) => (
              <tr
                key={row.sourceResourceId}
                className="odd:bg-white even:bg-slate-50"
              >
                <td className="border-b px-3 py-2">{row.sourceResourceName}</td>
                {(hasSchemaProperty(sourceServerType) ||
                  hasDatasetProperty(sourceServerType) ||
                  hasBucketProperty(sourceServerType)) && (
                  <td className="border-b px-3 py-2">{row.sourceSchema}</td>
                )}
                <td className="border-b p-1">
                  {targetServerResources.length > 0 ? (
                    <div className="flex flex-col gap-1">
                      <select
                        aria-label={`Target resource for ${row.sourceResourceName}`}
                        className="w-full rounded border border-slate-300 bg-white px-2 py-1.5"
                        value={row.targetResourceId}
                        onChange={(event) =>
                          updateTargetResource(row, event.currentTarget.value)
                        }
                      >
                        <option value="">
                          {canCreateSyntheticTarget(targetServerType)
                            ? 'Create new target'
                            : 'Select target'}
                        </option>
                        {targetServerResources.map((resource) => (
                          <option
                            key={String(resource.resourceID)}
                            value={String(resource.resourceID)}
                          >
                            {resource.resourceName}
                          </option>
                        ))}
                      </select>
                      {!row.targetResourceId &&
                        canCreateSyntheticTarget(targetServerType) && (
                          <input
                            aria-label={`New target resource for ${row.sourceResourceName}`}
                            className="w-full rounded border border-slate-300 bg-white px-2 py-1.5"
                            value={row.targetResourceName}
                            onChange={(event) =>
                              updateMapping(row.sourceResourceId, {
                                targetResourceName: event.currentTarget.value,
                              })
                            }
                          />
                        )}
                    </div>
                  ) : canCreateSyntheticTarget(targetServerType) ? (
                    <input
                      aria-label={`New target resource for ${row.sourceResourceName}`}
                      className="w-full rounded border border-slate-300 bg-white px-2 py-1.5"
                      value={row.targetResourceName}
                      onChange={(event) =>
                        updateMapping(row.sourceResourceId, {
                          targetResourceName: event.currentTarget.value,
                        })
                      }
                    />
                  ) : (
                    <span className="text-slate-500">
                      No target resources found
                    </span>
                  )}
                </td>
                {(hasSchemaProperty(targetServerType) ||
                  hasDatasetProperty(targetServerType) ||
                  hasBucketProperty(targetServerType)) && (
                  <td className="border-b p-1">
                    {!row.targetResourceId &&
                    hasSchemaProperty(targetServerType) ? (
                      <input
                        aria-label={`New target schema for ${row.sourceResourceName}`}
                        className="w-full rounded border border-slate-300 bg-white px-2 py-1.5"
                        value={row.targetSchema}
                        onChange={(event) =>
                          updateMapping(row.sourceResourceId, {
                            targetSchema: event.currentTarget.value,
                          })
                        }
                      />
                    ) : (
                      row.targetSchema
                    )}
                  </td>
                )}
                <td className="border-b p-1">
                  <input
                    aria-label={`Pipeline name for ${row.sourceResourceName}`}
                    className="w-full rounded border border-slate-300 bg-white px-2 py-1.5"
                    value={row.pipelineName}
                    onChange={(event) =>
                      updateMapping(row.sourceResourceId, {
                        pipelineName: event.currentTarget.value,
                      })
                    }
                  />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
};

export default React.memo(ResourceMapping);
