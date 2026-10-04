import { toast } from 'sonner';
import { SupportedServer } from '../../../models/everyarrow/SupportedServer';
import { sendEvent, sendQuery } from '../../../hooks/useBackend';
import { Resource } from '../../../models/everyarrow/Resource';
import { PipelineMetadata } from '../../../models/everyarrow/PipelineMetadata';
import { Behavior } from '../../../models/everyarrow/Bahavior';
import { SourceToTargetMapping } from '../../../models/everyarrow/SourceToTargetMapping';
import { Server } from '../../../models/everyarrow/Server';
import { TemplateType } from '../../../models/everyarrow/TemplateType';
import { ServerType } from '../../../models/everyarrow/ServerType';
import { availableBehaviors } from './Pipelines/pipeline-editor/store';
import { ResourceMapping } from '../../../components/ResourceMapping';

export const getDefaultPerchEnvironment = async (): Promise<string> => {
  const environments = await sendQuery(
    null,
    { type: 'get_environments', params: {} }
  );
  const environment = Array.isArray(environments)
    ? environments[0]?.name
    : null;

  if (!environment) {
    throw new Error('Perch has no configured environment.');
  }

  return environment;
};

export const validateConnectionParams = (
  serverName: string | null,
  selectedServer: SupportedServer | null,
  serverConnectionDetails: Record<string, unknown>
): boolean => {
  if (selectedServer == null) {
    toast.error('Server must be selected');
    return false;
  }

  const emptyFields: string[] = [];

  if (serverName == null) {
    emptyFields.push('Server Name');
  }

  for (const [key, value] of Object.entries(serverConnectionDetails)) {
    const normalizedValue =
      typeof value === 'string' ||
      typeof value === 'number' ||
      typeof value === 'boolean'
        ? String(value).trim()
        : '';

    if (normalizedValue.length === 0) {
      emptyFields.push(key);
    }
  }

  if (emptyFields.length !== 0) {
    toast.error(emptyFields.join(', ').concat(' must not be empty'));
    return false;
  }

  return true;
};

export const createCustomerServer = async (
  supportedServer: SupportedServer,
  serverName: string,
  serverConnectionDetails: Record<string, string>
): Promise<number | null> => {
  return sendEvent(null, {
    type: 'create_customer_server',
    params: {
      name: serverName,
      connection_properties: serverConnectionDetails,
      supported_server_id: supportedServer?.id,
    },
  })
    .then(({ id }) => {
      toast.success('Connection created!');
      return id;
    })
    .catch((error) => {
      toast.error(
        'Unable to create connection. Error: ' + (error as Error).message,
        {
          duration: 3000,
        }
      );
      return null;
    });
};

export const createServer = (
  id: number,
  name: string,
  connectionDetails: Record<string, string>,
  type: ServerType,
  supportedServerName?: string | null
): Server => {
  const server: Server = {
    id,
    name,
    connectionDetails,
    type,
    additionalProperties: null,
  };

  if (supportedServerName) {
    server.connectionDetails[
      type.toLocaleLowerCase().concat('Type')
    ] = supportedServerName.concat('Server');
  }

  return server;
};

// Legacy PMD adapter retained for callers outside the versioned DITTOE wizard
// draft path. Repaired wizards must prepare through the backend contract.
export const createSQLMirrorPipelineMetadataList = (
  sourceServerResources: Resource[],
  targetServerResources: Resource[],
  targetServer: Server,
  resourceMappings: ResourceMapping[] = []
): PipelineMetadata[] => {
  const pipelineMetadataList: PipelineMetadata[] = [];
  const isBucketBackedTarget =
    typeof targetServer.connectionDetails?.bucket === 'string' &&
    targetServer.connectionDetails.bucket.trim().length > 0;
  const targetServerTypeHint = [
    targetServer.type,
    targetServer.connectionDetails?.apiType,
    targetServer.connectionDetails?.databaseType,
    targetServer.connectionDetails?.fileType,
    targetServer.connectionDetails?.streamType,
  ]
    .filter((value): value is string => typeof value === 'string')
    .join(' ')
    .toLowerCase();
  const isDatabaseBackedTarget =
    targetServerTypeHint.includes('postgresql') ||
    targetServerTypeHint.includes('mysql') ||
    targetServerTypeHint.includes('mssql') ||
    targetServerTypeHint.includes('sqlite');
  const isDatasetBackedTarget = targetServerTypeHint.includes('bigquery');
  const isSyntheticFileTarget =
    targetServerTypeHint.includes('sftp') ||
    targetServerTypeHint.includes('ftp') ||
    targetServerTypeHint.includes('localfile');

  const buildSyntheticBucketTargetName = (sourceResourceName: string) => {
    return /\.[^/.]+$/.test(sourceResourceName)
      ? sourceResourceName
      : `${sourceResourceName}.csv`;
  };

  const sourceRetrievalBehavior: Behavior = {
    behaviorType: 'SourceRetrieval',
    name: 'SourceRetrieval',
    description: 'Used to retrieve data from the source resource',
    properties: {},
  };

  const targetInsertUpdateBehavior: Behavior = {
    behaviorType: 'TargetInsertUpdate',
    name: 'TargetInsertUpdate',
    description: 'Used to write data to the target resource',
    properties: {},
  };

  const instrumentationBehavior: Behavior = {
    behaviorType: 'Instrumentation',
    name: 'Instrumentation',
    description: 'Used for pipeline instrumentation',
    properties: {},
  };

  const transformationBehavior: Behavior = {
    behaviorType: 'Transformation',
    name: 'Transformation',
    description: 'Apply tansformation using DEAL',
    properties: {},
  };

  const normalizeIdentityPart = (value: string | undefined) =>
    value?.trim().toLocaleLowerCase() || '';

  const getSourceLocation = (resource: Resource) =>
    resource.resourceProperties?.schema ||
    resource.resourceProperties?.dataset ||
    resource.resourceProperties?.bucket ||
    '';

  const findSourceMapping = (sourceResource: Resource) => {
    const idMatch = resourceMappings.find(
      (mapping) =>
        mapping.sourceResourceId === String(sourceResource.resourceID) &&
        normalizeIdentityPart(mapping.sourceResourceName) ===
          normalizeIdentityPart(sourceResource.resourceName) &&
        normalizeIdentityPart(mapping.sourceSchema) ===
          normalizeIdentityPart(getSourceLocation(sourceResource))
    );
    if (idMatch) return idMatch;

    const identityMatches = resourceMappings.filter(
      (mapping) =>
        normalizeIdentityPart(mapping.sourceResourceName) ===
          normalizeIdentityPart(sourceResource.resourceName) &&
        normalizeIdentityPart(mapping.sourceSchema) ===
          normalizeIdentityPart(getSourceLocation(sourceResource))
    );
    if (identityMatches.length > 1) {
      throw new Error(
        `Source mapping is ambiguous for ${getSourceLocation(sourceResource)}.${sourceResource.resourceName}.`
      );
    }
    return identityMatches[0];
  };

  for (const sourceResource of sourceServerResources) {
    // Find mapping for this source resource
    const mapping = findSourceMapping(sourceResource);

    // Skip resources that don't have a mapping if mappings are provided
    if (
      resourceMappings.length > 0 &&
      (!mapping ||
        (!mapping.targetResourceId &&
          !isBucketBackedTarget &&
          !isDatabaseBackedTarget &&
          !isDatasetBackedTarget &&
          !isSyntheticFileTarget))
    ) {
      continue;
    }


    // Find the corresponding target resource for this source resource
    let targetResource = targetServerResources.find(
      (target) => target.resourceID === Number(mapping?.targetResourceId)
    );

    if (!targetResource && isBucketBackedTarget) {
      const syntheticTargetName =
        mapping?.targetResourceName?.trim() ||
        buildSyntheticBucketTargetName(sourceResource.resourceName);

      targetResource = {
        resourceID: Number(mapping?.targetResourceId) || 1,
        resourceName: syntheticTargetName,
        server: targetServer,
        serverType: targetServer.type,
        resourceProperties: {
          bucket: targetServer.connectionDetails.bucket,
        },
        fields: sourceResource.fields.map((field) => ({ ...field })),
        strategy: sourceResource.strategy,
      };
    }

    if (
      !targetResource &&
      (isDatabaseBackedTarget || isDatasetBackedTarget)
    ) {
      const syntheticTargetName =
        mapping?.targetResourceName?.trim() || sourceResource.resourceName;

      const resourceProperties: Record<string, string> = {};
      if (mapping?.targetSchema?.trim()) {
        resourceProperties[
          isDatasetBackedTarget ? 'dataset' : 'schema'
        ] = mapping.targetSchema.trim();
      }

      targetResource = {
        resourceID: Number(mapping?.targetResourceId) || 1,
        resourceName: syntheticTargetName,
        server: targetServer,
        serverType: targetServer.type,
        resourceProperties,
        fields: sourceResource.fields.map((field) => ({ ...field })),
        strategy: sourceResource.strategy,
      };
    }

    if (!targetResource && isSyntheticFileTarget) {
      const syntheticTargetName =
        mapping?.targetResourceName?.trim() ||
        buildSyntheticBucketTargetName(sourceResource.resourceName);

      targetResource = {
        resourceID: Number(mapping?.targetResourceId) || 1,
        resourceName: syntheticTargetName,
        server: targetServer,
        serverType: targetServer.type,
        resourceProperties: {},
        fields: sourceResource.fields.map((field) => ({ ...field })),
        strategy: sourceResource.strategy,
      };
    }

    if (targetResource == null) {
      throw new Error('Target resource not found.');
    }

    // Create source-to-target field mappings using case-insensitive matching
    const S2TMap: SourceToTargetMapping[] = [];
    
    for (const sourceField of sourceResource.fields) {
      // Find matching target field using case-insensitive comparison
      const matchingTargetField = targetResource.fields.find(
        (targetField) => 
          targetField.name.toLowerCase() === sourceField.name.toLowerCase()
      );

      // Only add mapping if target field was found
      if (matchingTargetField) {
        S2TMap.push({
          sourceField: sourceField,
          targetField: matchingTargetField,
        });
      }
    }

    targetResource.fields = S2TMap.map((mapping) => mapping.targetField);
    targetResource.server = targetServer;
    
    const pipelineMetadata = {
      sourceResourceToProcess: sourceResource,
      targetResourceToProcess: targetResource,
      behaviors: [
        sourceRetrievalBehavior,
        targetInsertUpdateBehavior,
        instrumentationBehavior,
        transformationBehavior
      ],
      globalProperties: {},
      S2TMap: S2TMap,
      // Use the pipeline name from the resource mapping if available, otherwise use the default name
      shortName:
        mapping?.pipelineName ||
        `${sourceResource.server.name}-${sourceResource.resourceName} To ${targetResource.server.name}-${targetResource.resourceName}`,
      templateType:
        `${sourceResource.server.type}To${targetResource.server.type}` as TemplateType,
      description: 'Pipeline generated from Get Started with EveryArrow Wizard',
    } as PipelineMetadata;

    pipelineMetadataList.push(pipelineMetadata);
  }

  return pipelineMetadataList;
};

export const createPipelineMetadataList = (
  sourceServerResources: Resource[],
  targetServerResources: Resource[],
): PipelineMetadata[] => {
  if (sourceServerResources.length !== targetServerResources.length) {
    throw new Error(
      'Source and target server resources must have the same length'
    );
  }

  const pipelineMetadataList: PipelineMetadata[] = [];


  for (let i = 0; i < sourceServerResources.length; i++) {
    const sourceResource = sourceServerResources[i];
    const targetResource = targetServerResources[i];

    const pipelineMetadata = {
      sourceResourceToProcess: sourceResource,
      targetResourceToProcess: targetResource,
      behaviors: availableBehaviors,
      globalProperties: {},
      S2TMap: [],
      shortName: `${sourceResource.server.name}-${sourceResource.resourceName} To ${targetResource.server.name}-${targetResource.resourceName}`,
      templateType:
        `${sourceResource.server.type}To${targetResource.server.type}` as TemplateType,
      description: 'Pipeline generated from add pipeline wizard',
      id: '',
      createDate: new Date(),
      createdBy: '',
      lastUpdatedBy: '',
      lastUpdatedDate: new Date(),
    };

    pipelineMetadataList.push(pipelineMetadata);
  }

  return pipelineMetadataList;
};

export const initializeBehaviors = (pipelineMetadata: PipelineMetadata) => {
  // add only missing behaviors to metadata
  for (const behavior of availableBehaviors) {
    if (
      !pipelineMetadata.behaviors.some(
        (b) => b.behaviorType === behavior.behaviorType
      )
    ) {
      pipelineMetadata.behaviors.push(behavior);
    }
  }
};
