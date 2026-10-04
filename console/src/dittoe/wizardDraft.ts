import type { Field } from '../models/everyarrow/Field';
import type { Resource } from '../models/everyarrow/Resource';
import type { Server } from '../models/everyarrow/Server';
import type {
  DittoeDiscoveredField,
  DittoeDiscoveredResource,
  DittoeResourceReference,
} from './discoveryContract';
import { qualifiedResourceKey } from './discoveryContract';

export type DittoeFieldSelectionMode = 'ALL' | 'EXPLICIT';

export interface DittoeWizardResource extends Resource {
  dittoe: {
    key: string;
    reference: DittoeResourceReference;
    strategyId: number;
    fieldSelection: {
      mode: DittoeFieldSelectionMode;
      fieldNames: string[];
    };
  };
}

// The legacy PMD builder still requires a numeric field during Recipe 4. It is
// never used as wizard identity; UI keys and draft intent use `dittoe.key`.
const stableLegacyResourceId = (key: string) => {
  let value = 2166136261;
  for (let index = 0; index < key.length; index += 1) {
    value ^= key.charCodeAt(index);
    value = Math.imul(value, 16777619);
  }
  const positiveValue = (value >>> 0) & 0x7fffffff;
  return positiveValue || 1;
};

export const isDittoeWizardResource = (
  resource: Resource
): resource is DittoeWizardResource =>
  'dittoe' in resource &&
  typeof (resource as Partial<DittoeWizardResource>).dittoe?.key === 'string';

export const resourceSelectionKey = (resource: Resource) =>
  isDittoeWizardResource(resource) ? resource.dittoe.key : resource.resourceID;

export const toWizardResource = (
  discovered: DittoeDiscoveredResource,
  server: Server,
  strategyId: number,
  legacyStrategyPath?: string
): DittoeWizardResource => {
  const key = qualifiedResourceKey(discovered.reference);
  return {
    resourceID: stableLegacyResourceId(key),
    resourceName: discovered.reference.resource_name,
    server,
    serverType: server.type,
    resourceProperties: discovered.properties,
    fields: [],
    strategy: legacyStrategyPath ?? '',
    dittoe: {
      key,
      reference: discovered.reference,
      strategyId,
      fieldSelection: { mode: 'ALL', fieldNames: [] },
    },
  };
};

export const toLegacyField = (field: DittoeDiscoveredField): Field => ({
  name: field.name,
  dataType: field.data_type as Field['dataType'],
  isNullable: field.nullable,
});

export const applyDittoeFieldSelection = (
  previous: Resource[],
  resource: DittoeWizardResource,
  fields: Field[],
  mode: DittoeFieldSelectionMode,
  defaultStrategyPath?: string
): Resource[] => {
  const key = resource.dittoe.key;
  const selected = previous.find(
    (candidate) => resourceSelectionKey(candidate) === key
  );
  if (mode === 'EXPLICIT' && fields.length === 0) {
    return previous.filter(
      (candidate) => resourceSelectionKey(candidate) !== key
    );
  }

  const next: DittoeWizardResource = {
    ...(selected && isDittoeWizardResource(selected) ? selected : resource),
    strategy: defaultStrategyPath ?? resource.strategy,
    fields,
    dittoe: {
      ...resource.dittoe,
      fieldSelection: {
        mode,
        fieldNames: mode === 'ALL' ? [] : fields.map((field) => field.name),
      },
    },
  };
  if (!selected) return [...previous, next];
  return previous.map((candidate) =>
    resourceSelectionKey(candidate) === key ? next : candidate
  );
};

export interface DittoeWizardDraft {
  contract_version: 1;
  project_id: string;
  name: string;
  description: string;
  source_customer_server_id: number;
  target_customer_server_id: number;
  perch_environment: string;
  pipelines: DittoeWizardDraftPipeline[];
}

export interface DittoeWizardDraftPipeline {
  client_entry_id: string;
  pipeline_name: string;
  source: {
    resource_reference: DittoeResourceReference;
    field_selection: {
      mode: DittoeFieldSelectionMode;
      field_names: string[];
    };
    strategy_id?: number;
  };
  target:
    | {
        mode: 'EXISTING';
        resource_reference: DittoeResourceReference;
        strategy_id?: number;
      }
    | {
        mode: 'DEFINE';
        definition: {
          resource_name: string;
          resource_properties: Record<string, string>;
        };
        strategy_id?: number;
      };
  field_mappings: Array<{
    source_field_name: string;
    target_field_name: string;
  }>;
}

export const wizardDraftSource = (resource: DittoeWizardResource) => ({
  resource_reference: resource.dittoe.reference,
  field_selection: {
    mode: resource.dittoe.fieldSelection.mode,
    field_names: resource.dittoe.fieldSelection.fieldNames,
  },
  strategy_id: resource.dittoe.strategyId,
});
