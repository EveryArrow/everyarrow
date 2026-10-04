import { useEffect, useState } from 'react';
import OrchestrationProgressView from './OrchestrationProgressView';
import type { DiscoveryProgress } from '../dittoe/discoveryProgress';
import ObjectNameInput from './ObjectNameInput';
import TargetCreationSettings from './TargetCreationSettings';
import {
  applySharedDataset,
  hasSharedDataset,
  sharedDataset,
} from '../dittoe/sharedDataset';
import type { Resource } from '../models/everyarrow/Resource';
import type { DittoeResourceDiscovery } from '../dittoe/discoveryContract';
import { qualifiedResourceKey } from '../dittoe/discoveryContract';
import {
  applyDiscoveredSourceFields,
  inheritSharedTargetSettings,
  reconcileDittoeResourceMappings,
  type DittoeResourceMapping,
  type DittoeTargetSelection,
} from '../dittoe/targetMapping';
import { isDittoeWizardResource } from '../dittoe/wizardDraft';
import { useDittoeResourceFields } from '../hooks/useDittoeResourceDiscovery';

interface Props {
  projectId: string;
  sourceResources: Resource[];
  targetDiscovery: DittoeResourceDiscovery | undefined;
  targetDiscoveryError: Error | undefined;
  targetDiscoveryLoading: boolean;
  targetDiscoveryProgress?: DiscoveryProgress | undefined;
  previewError: string | undefined;
  mappings: DittoeResourceMapping[];
  onMappingsChange: (mappings: DittoeResourceMapping[]) => void;
  showOrchestrationName?: boolean;
  orchestrationName?: string;
  onOrchestrationNameChange?: (name: string) => void;
}

const sameMapping = (
  left: DittoeResourceMapping,
  right: DittoeResourceMapping
) => JSON.stringify(left) === JSON.stringify(right);

const describeIdentity = (identity: Record<string, string>) =>
  Object.entries(identity)
    .map(([key, value]) => `${key}: ${value}`)
    .join(', ');

const MappingRow = ({
  projectId,
  source,
  discovery,
  mapping,
  onChange,
  dataset,
  selected,
  onSelect,
  sharedProperties,
}: {
  projectId: string;
  source: Resource;
  discovery: DittoeResourceDiscovery;
  mapping: DittoeResourceMapping;
  onChange: (mapping: DittoeResourceMapping) => void;
  dataset?: string | undefined;
  selected: boolean;
  onSelect: () => void;
  sharedProperties: Record<string, string>;
}) => {
  const [fieldsOpen, setFieldsOpen] = useState(false);
  const target = mapping.target;
  const sourceReference = isDittoeWizardResource(source)
    ? source.dittoe.reference
    : undefined;
  const { data: sourceFields, error: sourceFieldsError } =
    useDittoeResourceFields(projectId, 'SOURCE', fieldsOpen ? sourceReference : undefined);
  const targetReference =
    mapping.target.mode === 'EXISTING'
      ? mapping.target.resourceReference
      : undefined;
  const { data: targetFields, error: targetFieldsError } =
    useDittoeResourceFields(projectId, 'TARGET', fieldsOpen ? targetReference : undefined);

  useEffect(() => {
    if (!sourceFields || !isDittoeWizardResource(source) || (mapping.target.mode === 'EXISTING' && !targetFields)) return;
    const discoveredNames = sourceFields.fields.map(({ name }) => name);
    const selectedNames =
      source.dittoe.fieldSelection.mode === 'ALL'
        ? discoveredNames
        : source.dittoe.fieldSelection.fieldNames.filter((name) =>
            discoveredNames.includes(name)
          );
    const next = applyDiscoveredSourceFields(mapping, selectedNames, discovery.target_definition?.field_name_rules,
      targetFields?.fields.map(field => field.name));
    if (!sameMapping(next, mapping)) onChange(next);
  }, [mapping, onChange, sourceFields, targetFields, discovery.target_definition?.field_name_rules]);

  const setTarget = (value: string) => {
    let target: DittoeTargetSelection = { mode: 'UNSELECTED' };
    if (value === '__define__' && discovery.target_definition) {
      target = {
        mode: 'DEFINE',
        resourceName: source.resourceName,
        resourceProperties: { ...Object.fromEntries(
          discovery.target_definition.required_properties.map(({ key }) => [
            key,
            key === 'dataset' && dataset !== undefined ? dataset : '',
          ])
        ), ...sharedProperties },
        strategyId: mapping.target.mode === 'UNSELECTED' ? discovery.strategy.default_id : mapping.target.strategyId,
      };
    } else {
      const resource = discovery.resources.find(
        ({ reference }) => qualifiedResourceKey(reference) === value
      );
      if (resource) {
        target = {
          mode: 'EXISTING',
          resourceReference: resource.reference,
          strategyId: discovery.strategy.default_id,
        };
      }
    }
    onChange({ ...mapping, target });
  };

  const targetValue =
    mapping.target.mode === 'EXISTING'
      ? qualifiedResourceKey(mapping.target.resourceReference)
      : mapping.target.mode === 'DEFINE'
        ? '__define__'
        : '';
  const allowedTargetFields = new Set(
    targetFields?.fields.map(({ name }) => name) ?? []
  );

  return (
    <tr id={`dittoe-mapping-${mapping.clientEntryId}`} tabIndex={-1} className="border-t border-gray-200 align-top [&>td]:p-3">
      <td><input type="checkbox" aria-label={`Select ${source.resourceName}`} checked={selected} onChange={onSelect} /></td>
      <td className="font-medium">{source.resourceName}</td>
      <td>
      <label className="block text-sm font-medium text-gray-800">
        Pipeline name
        <input
          aria-label={`Pipeline name for ${source.resourceName}`}
          className="mt-1 w-full rounded border border-gray-300 px-3 py-2"
          value={mapping.pipelineName}
          onChange={(event) =>
            onChange({ ...mapping, pipelineName: event.target.value })
          }
        />
      </label>
      </td><td>
      <label className="block text-sm font-medium text-gray-800">
        Target decision
        <select
          aria-label={`Target decision for ${source.resourceName}`}
          className="mt-1 w-full rounded border border-gray-300 px-3 py-2"
          value={targetValue}
          onChange={(event) => setTarget(event.target.value)}
        >
          <option value="" disabled={dataset !== undefined}>
            Choose an existing target or define a new one
          </option>
          {discovery.resources
            .filter(
              ({ reference }) =>
                dataset === undefined ||
                (Boolean(dataset) &&
                  reference.identity_properties.dataset === dataset)
            )
            .map(({ reference }) => {
              const key = qualifiedResourceKey(reference);
              const identity = describeIdentity(reference.identity_properties);
              return (
                <option key={key} value={key}>
                  {reference.resource_name}
                  {identity ? ` (${identity})` : ''}
                </option>
              );
            })}
          {discovery.target_definition && (
            <option value="__define__">
              Define new {discovery.target_definition.resource_name_label}
            </option>
          )}
        </select>
      </label>

      </td><td>
      {target.mode !== 'UNSELECTED' && (
        <label className="block text-sm font-medium text-gray-800">
          Write strategy
          <select
            aria-label={`Write strategy for ${source.resourceName}`}
            className="mt-1 w-full rounded border border-gray-300 px-3 py-2"
            value={target.strategyId}
            onChange={(event) =>
              onChange({
                ...mapping,
                target: {
                  ...target,
                  strategyId: Number(event.target.value),
                },
              })
            }
          >
            {discovery.strategy.options.map(({ id, name }) => (
              <option key={id} value={id}>
                {name}
              </option>
            ))}
          </select>
        </label>
      )}

      </td><td>
      {target.mode === 'DEFINE' && discovery.target_definition && (
        <div className="grid gap-3 md:grid-cols-2">
          <label className="block text-sm font-medium text-gray-800">
            {discovery.target_definition.resource_name_label}
            <ObjectNameInput
              rules={discovery.target_definition.resource_name_rules}
              aria-label={discovery.target_definition.resource_name_label}
              className="mt-1 w-full rounded border border-gray-300 px-3 py-2"
              value={target.resourceName}
              onChange={(event) =>
                onChange({
                  ...mapping,
                  target: {
                    ...target,
                    resourceName: event.target.value,
                  },
                })
              }
            />
          </label>
          {discovery.target_definition.required_properties
            .filter(
              (descriptor) =>
                (dataset === undefined || descriptor.key !== 'dataset') &&
                descriptor.key !== discovery.target_definition?.creation?.resource_property
            )
            .map((descriptor) => (
              <label
                className="block text-sm font-medium text-gray-800"
                key={descriptor.key}
              >
                {descriptor.display_name}
                {descriptor.required ? ' *' : ''}
                <ObjectNameInput
                  rules={descriptor.name_rules}
                  required={descriptor.required}
                  aria-label={descriptor.display_name}
                  className="mt-1 w-full rounded border border-gray-300 px-3 py-2"
                  value={target.resourceProperties[descriptor.key] ?? ''}
                  onChange={(event) =>
                    onChange({
                      ...mapping,
                      target: {
                        ...target,
                        resourceProperties: {
                          ...target.resourceProperties,
                          [descriptor.key]: event.target.value,
                        },
                      },
                    })
                  }
                />
              </label>
            ))}
        </div>
      )}

      </td><td className="min-w-64">
      <details onToggle={(event) => setFieldsOpen(event.currentTarget.open)}>
        <summary className="cursor-pointer text-sm font-semibold text-gray-800">
          Field mappings{mapping.sourceFieldNames.length > 0 ? ` (${mapping.fieldMappings.length})` : ' (automatic)'}
        </summary>
        {sourceFieldsError && (
          <p role="alert" className="mt-2 text-sm text-red-700">
            Unable to load source fields: {(sourceFieldsError as Error).message}
          </p>
        )}
        {!sourceFields && !sourceFieldsError && (
          <p className="mt-2 text-sm text-gray-600">Loading source fields…</p>
        )}
        {targetFieldsError && (
          <p role="alert" className="mt-2 text-sm text-red-700">
            Unable to load target fields: {(targetFieldsError as Error).message}
          </p>
        )}
        <div className="mt-2 space-y-2">
          {mapping.fieldMappings.map((fieldMapping, index) => (
            <div
              className="grid grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)] items-center gap-3"
              key={fieldMapping.sourceFieldName}
            >
              <span className="truncate text-sm text-gray-800">
                {fieldMapping.sourceFieldName}
              </span>
              <span aria-hidden="true">→</span>
              {mapping.target.mode === 'EXISTING' ? (
                <select
                  aria-label={`Target field for ${fieldMapping.sourceFieldName}`}
                  className="rounded border border-gray-300 px-3 py-2"
                  value={fieldMapping.targetFieldName}
                  onChange={(event) => {
                    const fieldMappings = [...mapping.fieldMappings];
                    fieldMappings[index] = {
                      ...fieldMapping,
                      targetFieldName: event.target.value,
                    };
                    onChange({ ...mapping, fieldMappings });
                  }}
                >
                  {!allowedTargetFields.has(fieldMapping.targetFieldName) && (
                    <option value={fieldMapping.targetFieldName}>
                      {fieldMapping.targetFieldName}
                    </option>
                  )}
                  {targetFields?.fields.map(({ name }) => (
                    <option key={name} value={name}>
                      {name}
                    </option>
                  ))}
                </select>
              ) : (
                <input
                  aria-label={`Target field for ${fieldMapping.sourceFieldName}`}
                  className="rounded border border-gray-300 px-3 py-2"
                  value={fieldMapping.targetFieldName}
                  onChange={(event) => {
                    const fieldMappings = [...mapping.fieldMappings];
                    fieldMappings[index] = {
                      ...fieldMapping,
                      targetFieldName: event.target.value,
                    };
                    onChange({ ...mapping, fieldMappings });
                  }}
                />
              )}
            </div>
          ))}
        </div>
      </details>
      </td>
    </tr>
  );
};

const DittoeResourceMapping = ({
  projectId,
  sourceResources,
  targetDiscovery,
  targetDiscoveryError,
  targetDiscoveryLoading,
  targetDiscoveryProgress,
  previewError,
  mappings,
  onMappingsChange,
  showOrchestrationName = false,
  orchestrationName = '',
  onOrchestrationNameChange,
}: Props) => {
  const [selectedRows, setSelectedRows] = useState<Set<string>>(new Set());
  const selectedMappings = mappings.filter(mapping => selectedRows.has(mapping.clientEntryId));
  useEffect(() => {
    if (!targetDiscovery) return;
    let next = reconcileDittoeResourceMappings(
      mappings,
      sourceResources,
      targetDiscovery
    );
    const creation = targetDiscovery.target_definition?.creation;
    next = inheritSharedTargetSettings(mappings, next, sourceResources, targetDiscovery);
    const dataset = sharedDataset(mappings);
    if (
      !creation && hasSharedDataset(targetDiscovery) &&
      dataset &&
      next.some(
        (entry) =>
          !mappings.some(
            (previous) => previous.clientEntryId === entry.clientEntryId
          )
      )
    ) {
      next = applySharedDataset(
        next,
        targetDiscovery,
        dataset,
        sourceResources
      );
    }
    if (JSON.stringify(next) !== JSON.stringify(mappings)) {
      onMappingsChange(next);
    }
  }, [mappings, onMappingsChange, sourceResources, targetDiscovery]);

  if (targetDiscoveryLoading) {
    return (
      <OrchestrationProgressView title="Loading target resources"
        message={targetDiscoveryProgress?.message ?? "Reading the target connection's resource catalog. Large catalogs can take longer."}>
        {targetDiscoveryProgress && (
          <p className="text-sm text-gray-600 tabular-nums">
            {targetDiscoveryProgress.discoveredCount} resources discovered · {targetDiscoveryProgress.elapsedSeconds}s elapsed
          </p>
        )}
      </OrchestrationProgressView>
    );
  }
  if (targetDiscoveryError) {
    return (
      <p
        className="m-4 rounded border border-red-200 bg-red-50 p-3 text-sm text-red-700"
        role="alert"
      >
        Target discovery failed: {targetDiscoveryError.message}
      </p>
    );
  }
  if (!targetDiscovery) {
    return (
      <p className="p-4 text-sm text-gray-700">
        Choose a saved target connection.
      </p>
    );
  }
  if (
    targetDiscovery.resources.length === 0 &&
    !targetDiscovery.capabilities.new_target_definition
  ) {
    return (
      <p
        className="m-4 rounded border border-amber-200 bg-amber-50 p-3 text-sm text-amber-800"
        role="status"
      >
        This connector has no existing target resources and cannot define a new
        one.
      </p>
    );
  }

  return (
    <div className="space-y-4 p-4 [color-scheme:light] [&_input]:bg-white [&_input]:text-gray-900 [&_select]:bg-white [&_select]:text-gray-900">
      {targetDiscovery.target_definition?.creation && <TargetCreationSettings discovery={targetDiscovery}
        mappings={mappings} sources={sourceResources} onChange={onMappingsChange} />}
      {hasSharedDataset(targetDiscovery) && !targetDiscovery.target_definition?.creation && (
        <label className="block text-sm font-medium text-gray-800">
          Dataset *
          <select
            aria-label="Dataset"
            required
            className="mt-1 w-full rounded border border-gray-300 px-3 py-2"
            value={sharedDataset(mappings)}
            onChange={(event) =>
              onMappingsChange(
                applySharedDataset(
                  mappings,
                  targetDiscovery,
                  event.target.value,
                  sourceResources
                )
              )
            }
          >
            <option value="">Choose an existing dataset</option>
            {(targetDiscovery.target_definition?.required_properties.find(({ key }) => key === 'dataset')?.options ?? []).map((dataset) => (
              <option key={dataset} value={dataset}>{dataset}</option>
            ))}
          </select>
          <span className="mt-1 block text-sm text-gray-600">
            Applies to every target table. Choose an existing dataset; each
            pipeline saves this value.
          </span>
          {!targetDiscovery.target_definition?.required_properties.find(({ key }) => key === 'dataset')?.options?.length && (
            <span role="alert" className="mt-1 block text-red-700">
              No dataset choices were returned. Check the saved connection&apos;s project and dataset-list permissions, then reload discovery.
            </span>
          )}
        </label>
      )}
      {previewError && (
        <p
          role="alert"
          className="rounded border border-red-200 bg-red-50 p-3 text-sm text-red-700"
        >
          Draft preview failed: {previewError}
        </p>
      )}
      {showOrchestrationName && (
        <label className="block text-sm font-medium text-gray-800">
          Orchestration name
          <input
            aria-label="Orchestration name"
            className="mt-1 w-full rounded border border-gray-300 px-3 py-2"
            value={orchestrationName}
            onChange={(event) =>
              onOrchestrationNameChange?.(event.target.value)
            }
          />
        </label>
      )}
      {mappings.length > 0 && <div className="flex items-center gap-4 rounded border bg-gray-50 p-3">
        <span aria-live="polite">{selectedMappings.length} of {mappings.length} rows selected</span>
        <label className="flex items-center gap-2">Apply write strategy
          <select aria-label="Write strategy for selected rows" className="rounded border px-3 py-2"
            disabled={selectedMappings.length === 0 || selectedMappings.some(item => item.target.mode === 'UNSELECTED')}
            value="" onChange={event => {
              const strategyId = Number(event.target.value);
              if (!targetDiscovery.strategy.options.some(option => option.id === strategyId)) return;
              onMappingsChange(mappings.map(mapping => selectedRows.has(mapping.clientEntryId) && mapping.target.mode !== 'UNSELECTED'
                ? { ...mapping, target: { ...mapping.target, strategyId } } : mapping));
            }}>
            <option value="" disabled>Choose strategy</option>
            {targetDiscovery.strategy.options.map(option => <option key={option.id} value={option.id}>{option.name}</option>)}
          </select>
        </label>
      </div>}
      <div className="overflow-x-auto"><table className="w-full text-left text-sm">
        <thead className="sticky top-0 bg-gray-100"><tr>
          <th className="p-3"><input type="checkbox" aria-label="Select all rows"
            checked={mappings.length > 0 && selectedMappings.length === mappings.length}
            ref={element => { if (element) element.indeterminate = selectedMappings.length > 0 && selectedMappings.length < mappings.length; }}
            onChange={event => setSelectedRows(event.target.checked ? new Set(mappings.map(item => item.clientEntryId)) : new Set())} /></th>
          {['Source', 'Pipeline name', 'Target decision', 'Write strategy', 'Target settings', 'Field mappings'].map(label => <th className="p-3" key={label}>{label}</th>)}
        </tr></thead><tbody>
      {mappings.map((mapping) => {
        const source = sourceResources.find(
          (resource) =>
            isDittoeWizardResource(resource) &&
            resource.dittoe.key === mapping.sourceResourceKey
        );
        if (!source) return null;
        return (
          <MappingRow
            key={mapping.clientEntryId}
            selected={selectedRows.has(mapping.clientEntryId)}
            onSelect={() => setSelectedRows(previous => {
              const next = new Set(previous);
              if (next.has(mapping.clientEntryId)) next.delete(mapping.clientEntryId); else next.add(mapping.clientEntryId);
              return next;
            })}
            sharedProperties={(() => {
              const creation = targetDiscovery.target_definition?.creation;
              if (!creation) return {};
              const keys = [creation.resource_property, creation.policy_property, ...creation.required_properties.map(item => item.key)];
              const target = mapping.target;
              const properties = target.mode === 'DEFINE' ? target.resourceProperties : target.mode === 'EXISTING' ? target.resourceReference.identity_properties : {};
              return Object.fromEntries(keys.filter(key => properties[key] !== undefined).map(key => [key, properties[key]]));
            })()}
            projectId={projectId}
            source={source}
            discovery={targetDiscovery}
            mapping={mapping}
            dataset={
              hasSharedDataset(targetDiscovery)
                ? sharedDataset(mappings)
                : undefined
            }
            onChange={(next) =>
              onMappingsChange(
                mappings.map((candidate) =>
                  candidate.clientEntryId === next.clientEntryId
                    ? next
                    : candidate
                )
              )
            }
          />
        );
      })}
        </tbody></table></div>
    </div>
  );
};

export default DittoeResourceMapping;
