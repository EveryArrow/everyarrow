import type { Field } from '../models/everyarrow/Field';
import type { Resource } from '../models/everyarrow/Resource';

export function applyResourceFieldSelection(
  previous: Resource[],
  resource: Resource,
  fields: Field[],
  defaultStrategy?: string
): Resource[] {
  const selectedResource = previous.find(
    (selected) => selected.resourceID === resource.resourceID
  );

  if (!selectedResource) {
    if (fields.length === 0) return previous;
    return [
      ...previous,
      {
        ...resource,
        strategy: defaultStrategy ?? resource.strategy,
        fields,
      },
    ];
  }

  return previous.map((selected) =>
    selected.resourceID === resource.resourceID
      ? { ...selected, fields }
      : selected
  );
}
