import type { DittoeResourceDiscovery } from './discoveryContract';

export type FieldNameRules = NonNullable<DittoeResourceDiscovery['target_definition']>['field_name_rules'];

export function targetFieldNameError(name: string, rules: FieldNameRules): string | undefined {
  if (!rules) return undefined;
  const allowed = new RegExp(`^(?:${rules.allowed_character_pattern})$`, 'u');
  return Array.from(name).every(character => allowed.test(character))
    ? undefined : `Target field ${name} contains a character the connector does not allow.`;
}

export function suggestTargetFieldName(sourceName: string, rules: FieldNameRules): string {
  if (!rules) return sourceName;
  const allowed = new RegExp(`^(?:${rules.allowed_character_pattern})$`, 'u');
  const replacement = ['-', '_', '.'].find(character => allowed.test(character));
  // Leave unresolved names editable; validation reports them instead of silently losing characters.
  return Array.from(sourceName, character => allowed.test(character) ? character : replacement ?? character).join('');
}
