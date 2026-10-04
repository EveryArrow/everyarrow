import type { DittoeResourceDiscovery } from '../dittoe/discoveryContract';
import type { DittoeResourceMapping } from '../dittoe/targetMapping';
import type { Resource } from '../models/everyarrow/Resource';
import { isDittoeWizardResource } from '../dittoe/wizardDraft';
import ObjectNameInput from './ObjectNameInput';

interface Props {
  discovery: DittoeResourceDiscovery;
  mappings: DittoeResourceMapping[];
  sources: Resource[];
  onChange: (mappings: DittoeResourceMapping[]) => void;
}

export default function TargetCreationSettings({ discovery, mappings, sources, onChange }: Props) {
  const definition = discovery.target_definition;
  const creation = definition?.creation;
  if (!creation) return null;
  const resource = definition.required_properties.find(({ key }) => key === creation.resource_property);
  if (!resource) return null;
  const allProperties = mappings.map(({ target }) => target.mode === 'DEFINE' ? target.resourceProperties
    : target.mode === 'EXISTING' ? target.resourceReference.identity_properties : {});
  const properties: Record<string, string> = {};
  for (const key of [resource.key, creation.policy_property, ...creation.required_properties.map(item => item.key)]) {
    const values = new Set(allProperties.map(item => item[key] ?? ''));
    properties[key] = values.size === 1 ? [...values][0] : '';
  }
  const mixed = new Set(allProperties.map(item => item[resource.key] ?? '')).size > 1;
  const enabled = properties[creation.policy_property] === 'true';
  const update = (changes: Record<string, string>) => onChange(mappings.map((mapping) => {
    const target = mapping.target;
    const source = sources.find(item => isDittoeWizardResource(item) && item.dittoe.key === mapping.sourceResourceKey);
    const resourceName = target.mode === 'DEFINE' ? target.resourceName
      : target.mode === 'EXISTING' ? target.resourceReference.resource_name : source?.resourceName ?? '';
    const resourceProperties = {
      ...(target.mode === 'DEFINE' ? target.resourceProperties : target.mode === 'EXISTING' ? target.resourceReference.identity_properties : {}),
      ...changes,
    };
    const strategyId = target.mode === 'UNSELECTED' ? discovery.strategy.default_id : target.strategyId;
    const existing = discovery.resources.filter(({ reference }) => reference.resource_name === resourceName &&
      reference.identity_properties[creation.resource_property] === resourceProperties[creation.resource_property]);
    if (resourceProperties[creation.policy_property] !== 'true' && existing.length === 1) {
      return { ...mapping, target: { mode: 'EXISTING', resourceReference: existing[0].reference, strategyId } };
    }
    return { ...mapping, target: {
      mode: 'DEFINE', resourceName,
      strategyId, resourceProperties,
    } };
  }));
  return <fieldset className="space-y-3 rounded border border-gray-300 p-3">
    <legend className="px-1 font-semibold">Target {resource.display_name}</legend>
    <label className="flex items-center gap-2 text-sm">
      <input type="checkbox" checked={enabled} onChange={event => update({ [creation.policy_property]: String(event.target.checked) })} />
      Create if missing
    </label>
    <label className="block text-sm font-medium">
      {resource.display_name}
      {enabled ? <ObjectNameInput aria-label={resource.display_name} rules={resource.name_rules}
        className="mt-1 w-full rounded border px-3 py-2" value={properties[resource.key] ?? ''}
        onChange={event => update({ [resource.key]: event.target.value })} />
        : <select aria-label={resource.display_name} className="mt-1 w-full rounded border px-3 py-2"
          value={properties[resource.key] ?? ''} onChange={event => update({ [resource.key]: event.target.value })}>
          <option value="">{mixed ? `Mixed values — choose one ${resource.display_name} for all rows` : `Choose an existing ${resource.display_name}`}</option>
          {(resource.options ?? []).map(value => <option key={value} value={value}>{value}</option>)}
        </select>}
    </label>
    {enabled && creation.required_properties.map(setting => <label key={setting.key} className="block text-sm font-medium">
      {setting.display_name}{setting.required ? ' *' : ''}
      {setting.input_type === 'SELECT' ? <select aria-label={setting.display_name} required={setting.required}
        className="mt-1 w-full rounded border px-3 py-2" value={properties[setting.key] ?? ''}
        onChange={event => update({ [setting.key]: event.target.value })}>
        <option value="">Choose {setting.display_name}</option>
        {(setting.options ?? []).map(value => <option key={value} value={value}>{value}</option>)}
      </select> : <ObjectNameInput aria-label={setting.display_name} required={setting.required} rules={setting.name_rules}
        className="mt-1 w-full rounded border px-3 py-2" value={properties[setting.key] ?? ''}
        onChange={event => update({ [setting.key]: event.target.value })} />}
    </label>)}
    <p className="text-sm text-gray-600">Applies to all rows. Missing resources are created when you run the orchestration.</p>
  </fieldset>;
}
