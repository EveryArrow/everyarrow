import { suggestTargetFieldName, targetFieldNameError, type FieldNameRules } from './fieldNameRules';
import type {
  DittoeResourceDiscovery,
  DittoeResourceReference,
} from './discoveryContract';
import { qualifiedResourceKey } from './discoveryContract';
import type { DittoeWizardDraft, DittoeWizardResource } from './wizardDraft';
import { isDittoeWizardResource, wizardDraftSource } from './wizardDraft';
import type { Resource } from '../models/everyarrow/Resource';
import { hasSharedDataset, sharedDataset } from './sharedDataset';
import { objectNameError } from './objectNameRules';

export interface DittoeFieldMapping {
  sourceFieldName: string;
  targetFieldName: string;
}

export type DittoeTargetSelection =
  | { mode: 'UNSELECTED' }
  | {
      mode: 'EXISTING';
      resourceReference: DittoeResourceReference;
      strategyId: number;
    }
  | {
      mode: 'DEFINE';
      resourceName: string;
      resourceProperties: Record<string, string>;
      strategyId: number;
    };

export interface DittoeResourceMapping {
  clientEntryId: string;
  sourceResourceKey: string;
  targetCustomerServerId: number;
  pipelineName: string;
  sourceFieldNames: string[];
  target: DittoeTargetSelection;
  fieldMappings: DittoeFieldMapping[];
}

export interface DittoeDraftInput {
  projectId: string;
  name: string;
  description: string;
  sourceCustomerServerId: number;
  targetCustomerServerId: number;
  perchEnvironment: string;
  sourceResources: Resource[];
  mappings: DittoeResourceMapping[];
}

export const newClientEntryId = () => crypto.randomUUID();

const initialTarget = (
  source: DittoeWizardResource,
  discovery: DittoeResourceDiscovery
): DittoeTargetSelection => {
  const exactMatches = discovery.resources.filter(
    (candidate) =>
      candidate.reference.resource_name ===
      source.dittoe.reference.resource_name
  );
  if (exactMatches.length === 1) {
    return {
      mode: 'EXISTING',
      resourceReference: exactMatches[0].reference,
      strategyId: discovery.strategy.default_id,
    };
  }
  if (exactMatches.length === 0 && discovery.target_definition) {
    return {
      mode: 'DEFINE',
      resourceName: source.dittoe.reference.resource_name,
      resourceProperties: Object.fromEntries(
        discovery.target_definition.required_properties.map(({ key }) => [
          key,
          '',
        ])
      ),
      strategyId: discovery.strategy.default_id,
    };
  }
  return { mode: 'UNSELECTED' };
};

const targetBelongsToDiscovery = (
  target: DittoeTargetSelection,
  discovery: DittoeResourceDiscovery
) =>
  target.mode !== 'EXISTING' ||
  discovery.resources.some(
    ({ reference }) =>
      qualifiedResourceKey(reference) ===
      qualifiedResourceKey(target.resourceReference)
  );

export const reconcileDittoeResourceMappings = (
  previous: DittoeResourceMapping[],
  sourceResources: Resource[],
  targetDiscovery: DittoeResourceDiscovery,
  createId: () => string = newClientEntryId
): DittoeResourceMapping[] =>
  sourceResources.flatMap((resource) => {
    if (!isDittoeWizardResource(resource)) return [];
    const existing = previous.find(
      (candidate) => candidate.sourceResourceKey === resource.dittoe.key
    );
    if (
      existing &&
      existing.targetCustomerServerId ===
        targetDiscovery.connection.customer_server_id &&
      targetBelongsToDiscovery(existing.target, targetDiscovery)
    ) {
      return [existing];
    }
    return [
      {
        clientEntryId: existing?.clientEntryId ?? createId(),
        sourceResourceKey: resource.dittoe.key,
        targetCustomerServerId: targetDiscovery.connection.customer_server_id,
        pipelineName:
          existing?.pipelineName ?? `${resource.resourceName} Pipeline`,
        sourceFieldNames: existing?.sourceFieldNames ?? [],
        target: initialTarget(resource, targetDiscovery),
        fieldMappings: existing?.fieldMappings ?? [],
      },
    ];
  });

export const inheritSharedTargetSettings = (
  mappings: DittoeResourceMapping[],
  reconciled: DittoeResourceMapping[],
  sourceResources: Resource[],
  targetDiscovery: DittoeResourceDiscovery
): DittoeResourceMapping[] => {
  let next = reconciled;
  const creation = targetDiscovery.target_definition?.creation;
  const existingMappings = mappings.filter(item => item.targetCustomerServerId === targetDiscovery.connection.customer_server_id);
  if (creation && existingMappings.length > 0) {
    const keys = [creation.resource_property, creation.policy_property, ...creation.required_properties.map(item => item.key)];
    const properties: Record<string, string> = {};
    for (const key of keys) {
      const values = new Set(existingMappings.map(({ target }) => target.mode === 'DEFINE'
        ? target.resourceProperties[key] ?? '' : target.mode === 'EXISTING' ? target.resourceReference.identity_properties[key] ?? '' : ''));
      if (values.size === 1) properties[key] = [...values][0];
    }
    if (properties[creation.resource_property]) {
      next = next.map(mapping => {
        if (existingMappings.some(previous => previous.clientEntryId === mapping.clientEntryId)) return mapping;
        const source = sourceResources.find(item => isDittoeWizardResource(item) && item.dittoe.key === mapping.sourceResourceKey);
        if (!source) return mapping;
        const matches = targetDiscovery.resources.filter(({ reference }) => reference.resource_name === source.resourceName &&
          reference.identity_properties[creation.resource_property] === properties[creation.resource_property]);
        const target: DittoeTargetSelection = properties[creation.policy_property] !== 'true' && matches.length === 1
          ? { mode: 'EXISTING', resourceReference: matches[0].reference, strategyId: targetDiscovery.strategy.default_id }
          : { mode: 'DEFINE', resourceName: source.resourceName, resourceProperties: properties, strategyId: targetDiscovery.strategy.default_id };
        return { ...mapping, target };
      });
    }
  }
  return next;
};

export const applyDiscoveredSourceFields = (
  mapping: DittoeResourceMapping,
  sourceFieldNames: string[],
  fieldRules?: FieldNameRules,
  existingTargetNames?: string[]
): DittoeResourceMapping => {
  const existingTargets = new Map(
    mapping.fieldMappings.map(({ sourceFieldName, targetFieldName }) => [
      sourceFieldName,
      targetFieldName,
    ])
  );
  return {
    ...mapping,
    sourceFieldNames,
    fieldMappings: sourceFieldNames.map((sourceFieldName) => ({
      sourceFieldName,
      targetFieldName: resolveTargetFieldName(sourceFieldName, existingTargets.get(sourceFieldName),
        mapping.target.mode, fieldRules, existingTargetNames),
    })),
  };
};

function resolveTargetFieldName(source: string, previous: string | undefined,
  mode: DittoeTargetSelection['mode'], rules: FieldNameRules, existingNames?: string[]) {
  // Explicit edits and real exact identities take precedence over suggestions.
  if (previous !== undefined && previous !== source) return previous;
  if (mode === 'DEFINE') return previous ?? suggestTargetFieldName(source, rules);
  if (mode !== 'EXISTING' || !existingNames || existingNames.includes(source)) return previous ?? source;
  const suggestion = suggestTargetFieldName(source, rules);
  return existingNames.includes(suggestion) ? suggestion : previous ?? source;
}

export const validateDittoeResourceMappings = (
  mappings: DittoeResourceMapping[],
  sourceResources: Resource[],
  targetDiscovery: DittoeResourceDiscovery | undefined,
  options: { allowUnloadedFields?: boolean } = {}
): { valid: boolean; message: string; clientEntryId?: string } => {
  if (!targetDiscovery) {
    return {
      valid: false,
      message: 'Target discovery must finish before review.',
    };
  }
  if (mappings.length !== sourceResources.length || mappings.length === 0) {
    return { valid: false, message: 'Map every selected source resource.' };
  }
  if (hasSharedDataset(targetDiscovery) && !sharedDataset(mappings).trim()) {
    return {
      valid: false,
      message: 'Choose one Dataset for all target tables.',
    };
  }
  const datasetProperty = targetDiscovery.target_definition?.required_properties.find(
    ({ key }) => key === 'dataset'
  );
  const creation = targetDiscovery.target_definition?.creation;
  const createsPrerequisite = creation && mappings.every(({ target }) => target.mode === 'DEFINE' &&
    target.resourceProperties[creation.policy_property] === 'true');
  if (hasSharedDataset(targetDiscovery) && datasetProperty?.input_type === 'SELECT' &&
      !(createsPrerequisite && creation?.resource_property === datasetProperty.key) &&
      !datasetProperty.options?.includes(sharedDataset(mappings))) {
    return { valid: false, message: 'Choose an existing Dataset from the available choices.' };
  }
  const pipelineNames = new Set<string>();
  for (const mapping of mappings) {
    const invalid = (message: string) => ({
      valid: false,
      message: `${mapping.pipelineName || 'Unnamed pipeline'}: ${message}`,
      clientEntryId: mapping.clientEntryId,
    });
    const source = sourceResources.find(
      (resource) =>
        isDittoeWizardResource(resource) &&
        resource.dittoe.key === mapping.sourceResourceKey
    );
    if (!source || !isDittoeWizardResource(source)) {
      return { valid: false, message: 'A source resource selection is stale.' };
    }
    if (
      mapping.targetCustomerServerId !==
      targetDiscovery.connection.customer_server_id
    ) {
      return {
        valid: false,
        message: 'A target connection selection is stale.',
      };
    }
    const pipelineName = mapping.pipelineName.trim();
    if (!pipelineName) {
      return invalid('Every pipeline requires a name.');
    }
    if (pipelineNames.has(pipelineName)) {
      return invalid('Pipeline names must be unique.');
    }
    pipelineNames.add(pipelineName);
    const deferredFields = options.allowUnloadedFields &&
      mapping.sourceFieldNames.length === 0 && mapping.fieldMappings.length === 0;
    if (mapping.sourceFieldNames.length === 0 && !deferredFields) {
      return invalid(`Fields for ${source.resourceName} are not available yet.`);
    }
    const mappedSources = mapping.fieldMappings.map(
      ({ sourceFieldName }) => sourceFieldName
    );
    if (
      mapping.fieldMappings.length !== mapping.sourceFieldNames.length ||
      mapping.sourceFieldNames.some(
        (name) =>
          mappedSources.filter((candidate) => candidate === name).length !== 1
      ) ||
      mapping.fieldMappings.some(
        ({ targetFieldName }) => !targetFieldName.trim()
      )
    ) {
      return invalid(`Map every selected field for ${source.resourceName} exactly once.`);
    }
    const targetNames = mapping.fieldMappings.map(
      ({ targetFieldName }) => targetFieldName
    );
    if (new Set(targetNames).size !== targetNames.length) {
      return invalid(`Target field names for ${source.resourceName} must be unique.`);
    }
    if (mapping.target.mode === 'UNSELECTED') {
      return invalid(`Choose a target for ${source.resourceName}.`);
    }
    if (mapping.target.mode === 'EXISTING') {
      if (!targetBelongsToDiscovery(mapping.target, targetDiscovery)) {
        return {
          valid: false,
          message: 'An existing target selection is stale.',
        };
      }
      continue;
    }
    const definition = targetDiscovery.target_definition;
    if (!definition) {
      return {
        valid: false,
        message: 'This target connector cannot define a new resource.',
      };
    }
    for (const name of targetNames) {
      const error = targetFieldNameError(name, definition.field_name_rules);
      if (error) return invalid(error);
    }
    if (!mapping.target.resourceName.trim()) {
      return invalid(`${definition.resource_name_label} is required.`);
    }
    const allowedKeys = new Set(
      definition.required_properties.map(({ key }) => key)
    );
    if (definition.creation) {
      allowedKeys.add(definition.creation.policy_property);
      definition.creation.required_properties.forEach(({ key }) => allowedKeys.add(key));
    }
    if (
      Object.keys(mapping.target.resourceProperties).some(
        (key) => !allowedKeys.has(key)
      )
    ) {
      return {
        valid: false,
        message: 'Target properties no longer match the connector contract.',
      };
    }
    const resourceProperties = mapping.target.resourceProperties;
    const creating = definition.creation && resourceProperties[definition.creation.policy_property] === 'true';
    const properties = [...definition.required_properties,
      ...(creating ? definition.creation!.required_properties : [])];
    const missing = properties.find(
      ({ key, required }) =>
        required && !resourceProperties[key]?.trim()
    );
    if (missing) {
      return invalid(`${missing.display_name} is required.`);
    }
    for (const property of properties) {
      const error = objectNameError(resourceProperties[property.key] ?? '', property.name_rules);
      if (error) return invalid(`${property.display_name}: ${error}`);
    }
    const invalidChoice = properties.find(
      ({ key, input_type, options }) => input_type === 'SELECT' &&
        !(creating && key === definition.creation?.resource_property) &&
        !options?.includes(resourceProperties[key] ?? '')
    );
    if (invalidChoice) {
      return invalid(`Choose an existing ${invalidChoice.display_name}.`);
    }
  }
  return { valid: true, message: '' };
};

export const buildDittoeWizardDraft = (
  input: DittoeDraftInput
): DittoeWizardDraft => ({
  contract_version: 1,
  project_id: input.projectId,
  name: input.name.trim(),
  description: input.description,
  source_customer_server_id: input.sourceCustomerServerId,
  target_customer_server_id: input.targetCustomerServerId,
  perch_environment: input.perchEnvironment,
  pipelines: input.mappings.map((mapping) => {
    const source = input.sourceResources.find(
      (resource) =>
        isDittoeWizardResource(resource) &&
        resource.dittoe.key === mapping.sourceResourceKey
    );
    if (!source || !isDittoeWizardResource(source)) {
      throw new Error('A selected source resource is no longer available.');
    }
    if (mapping.target.mode === 'UNSELECTED') {
      throw new Error(`Choose a target for ${source.resourceName}.`);
    }
    const target =
      mapping.target.mode === 'EXISTING'
        ? {
            mode: 'EXISTING' as const,
            resource_reference: mapping.target.resourceReference,
            strategy_id: mapping.target.strategyId,
          }
        : {
            mode: 'DEFINE' as const,
            definition: {
              resource_name: mapping.target.resourceName,
              resource_properties: mapping.target.resourceProperties,
            },
            strategy_id: mapping.target.strategyId,
          };
    return {
      client_entry_id: mapping.clientEntryId,
      pipeline_name: mapping.pipelineName.trim(),
      source: wizardDraftSource(source),
      target,
      field_mappings: mapping.fieldMappings.map(
        ({ sourceFieldName, targetFieldName }) => ({
          source_field_name: sourceFieldName,
          target_field_name: targetFieldName,
        })
      ),
    };
  }),
});
