import type { DittoeResourceDiscovery } from './discoveryContract';

export interface DittoeResourceColumn {
  key: 'resource_name' | string;
  title: string;
}

export const dittoeResourceColumns = (
  presentation: DittoeResourceDiscovery['presentation']
): DittoeResourceColumn[] => [
  { key: 'resource_name', title: presentation.resource_name_label },
  ...presentation.resource_properties.map((property) => ({
    key: property.key,
    title: property.display_name,
  })),
];

export type DittoeCatalogState = 'UNSUPPORTED' | 'EMPTY' | 'READY';

export const dittoeCatalogState = (
  discovery: DittoeResourceDiscovery
): DittoeCatalogState => {
  if (!discovery.capabilities.resource_catalog) return 'UNSUPPORTED';
  return discovery.resources.length === 0 ? 'EMPTY' : 'READY';
};
