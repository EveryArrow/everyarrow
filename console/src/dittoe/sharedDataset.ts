import type { DittoeResourceDiscovery } from './discoveryContract';
import type { DittoeResourceMapping } from './targetMapping';
import type { Resource } from '../models/everyarrow/Resource';
import { isDittoeWizardResource } from './wizardDraft';

// BigQuery declares dataset as its sole qualified resource location.
export const hasSharedDataset = (discovery: DittoeResourceDiscovery) =>
  discovery.presentation.identity_property_keys.length === 1 &&
  discovery.presentation.identity_property_keys[0] === 'dataset';

export const sharedDataset = (mappings: DittoeResourceMapping[]): string => {
  const values = new Set(
    mappings.map(({ target }) =>
      target.mode === 'EXISTING'
        ? (target.resourceReference.identity_properties.dataset ?? '')
        : target.mode === 'DEFINE'
          ? (target.resourceProperties.dataset ?? '')
          : ''
    )
  );
  return values.size === 1 ? [...values][0] : '';
};

export const applySharedDataset = (
  mappings: DittoeResourceMapping[],
  discovery: DittoeResourceDiscovery,
  dataset: string,
  sources: Resource[] = []
): DittoeResourceMapping[] =>
  mappings.map((mapping) => {
    const target = mapping.target;
    const source = sources.find(
      (item) =>
        isDittoeWizardResource(item) &&
        item.dittoe.key === mapping.sourceResourceKey
    );
    const name =
      target.mode === 'EXISTING'
        ? target.resourceReference.resource_name
        : target.mode === 'DEFINE'
          ? target.resourceName
          : source?.resourceName;
    if (!name) return mapping;
    const strategyId =
      target.mode === 'UNSELECTED'
        ? discovery.strategy.default_id
        : target.strategyId;
    const matches = discovery.resources.filter(
      ({ reference }) =>
        reference.resource_name === name &&
        reference.identity_properties.dataset === dataset
    );
    if (dataset && matches.length === 1) {
      return {
        ...mapping,
        target: {
          mode: 'EXISTING',
          resourceReference: matches[0].reference,
          strategyId,
        },
      };
    }
    if (matches.length === 0 && discovery.target_definition) {
      return {
        ...mapping,
        target: {
          mode: 'DEFINE',
          resourceName: name,
          resourceProperties: {
            ...Object.fromEntries(
              Object.entries(target.mode === 'DEFINE' ? target.resourceProperties : {}).filter(
                ([key]) => discovery.target_definition?.required_properties.some(property => property.key === key)
              )
            ),
            dataset,
          },
          strategyId,
        },
      };
    }
    return { ...mapping, target: { mode: 'UNSELECTED' } };
  });
