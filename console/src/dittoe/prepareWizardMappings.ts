import type { FieldNameRules } from './fieldNameRules';
import type { Resource } from '../models/everyarrow/Resource';
import type { DittoeResourceFields, DittoeResourceReference } from './discoveryContract';
import { isDittoeWizardResource } from './wizardDraft';
import { applyDiscoveredSourceFields, type DittoeResourceMapping } from './targetMapping';

// Resolve unopened source rows and verify every existing target before submission.
// The backend still validates every explicit mapping against fresh discovery.
export async function prepareWizardMappings(
  mappings: DittoeResourceMapping[],
  sources: Resource[],
  loadFields: (reference: DittoeResourceReference) => Promise<DittoeResourceFields>,
  signal: AbortSignal,
  onProgress: (message: string, completed: number, total: number) => void,
  fieldRules?: FieldNameRules,
  loadTargetFields?: (reference: DittoeResourceReference) => Promise<DittoeResourceFields>,
): Promise<DittoeResourceMapping[]> {
  const prepared: DittoeResourceMapping[] = [];
  for (const mapping of mappings) {
    signal.throwIfAborted();
    const hasFields = mapping.sourceFieldNames.length > 0 || mapping.fieldMappings.length > 0;
    if (hasFields && mapping.target.mode !== 'EXISTING') {
      prepared.push(mapping);
      onProgress(`Field mappings ready: ${mapping.pipelineName}`, prepared.length, mappings.length);
      continue;
    }
    const source = sources.find(resource => isDittoeWizardResource(resource) && resource.dittoe.key === mapping.sourceResourceKey);
    if (!source || !isDittoeWizardResource(source)) throw new Error('A selected source resource is no longer available.');
    onProgress(`Preparing field mappings ${prepared.length + 1} of ${mappings.length}: ${source.resourceName}`, prepared.length, mappings.length);
    try {
      const fields = hasFields ? undefined : await loadFields(source.dittoe.reference);
      signal.throwIfAborted();
      const names = fields?.fields.map(field => field.name) ?? mapping.sourceFieldNames;
      const selected = hasFields ? mapping.sourceFieldNames : source.dittoe.fieldSelection.mode === 'ALL' ? names : source.dittoe.fieldSelection.fieldNames;
      if (selected.length === 0 || selected.some(name => !names.includes(name))) {
        throw new Error('Selected source fields are missing. Revisit the source selection.');
      }
      let targetNames: string[] | undefined;
      if (mapping.target.mode === 'EXISTING') {
        if (!loadTargetFields) throw new Error('Existing target field discovery is required.');
        onProgress(`Checking target fields ${prepared.length + 1} of ${mappings.length}: ${mapping.target.resourceReference.resource_name}`, prepared.length, mappings.length);
        const targetFields = await loadTargetFields(mapping.target.resourceReference);
        signal.throwIfAborted();
        targetNames = targetFields.fields.map(field => field.name);
      }
      const next = applyDiscoveredSourceFields(mapping, selected, fieldRules, targetNames);
      if (targetNames) {
        const missing = next.fieldMappings.find(field => !targetNames.includes(field.targetFieldName));
        if (missing) throw new Error(`Choose an existing target field for ${missing.sourceFieldName}; ${missing.targetFieldName} was not found.`);
        if (new Set(next.fieldMappings.map(field => field.targetFieldName)).size !== next.fieldMappings.length) {
          throw new Error('Target field mappings must be one-to-one. Review the field selections.');
        }
      }
      prepared.push(next);
      onProgress(`Field mappings ready: ${mapping.pipelineName}`, prepared.length, mappings.length);
    } catch (error) {
      signal.throwIfAborted();
      throw new Error(`${mapping.pipelineName}: Unable to prepare fields for ${source.resourceName}. ${error instanceof Error ? error.message : 'Please retry.'}`);
    }
  }
  return prepared;
}
