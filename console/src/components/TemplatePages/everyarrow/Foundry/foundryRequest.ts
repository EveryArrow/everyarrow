export interface FoundryQueryParameter {
  key: string;
  value: string;
  disabled: boolean;
}

export function readFoundryQueryParameters(value: unknown): FoundryQueryParameter[] {
  if (!Array.isArray(value)) return [];
  return value.flatMap((parameter: unknown) => {
    if (!parameter || typeof parameter !== 'object') return [];
    const record = parameter as Record<string, unknown>;
    if (typeof record.key !== 'string') return [];
    const fieldValue = record.value;
    return [{
      key: record.key,
      value: typeof fieldValue === 'string' || typeof fieldValue === 'number' || typeof fieldValue === 'boolean'
        ? String(fieldValue) : '',
      disabled: record.disabled === true,
    }];
  });
}

/** Replace only metadata-owned keys; repeated fields remain repeated query parameters. */
export function buildFoundryRequestUrl(rawUrl: string, parameters: FoundryQueryParameter[]): string {
  if (parameters.length === 0) return rawUrl;
  const hashIndex = rawUrl.indexOf('#');
  const fragment = hashIndex >= 0 ? rawUrl.slice(hashIndex) : '';
  const withoutFragment = hashIndex >= 0 ? rawUrl.slice(0, hashIndex) : rawUrl;
  const queryIndex = withoutFragment.indexOf('?');
  const path = queryIndex >= 0 ? withoutFragment.slice(0, queryIndex) : withoutFragment;
  const query = new URLSearchParams(queryIndex >= 0 ? withoutFragment.slice(queryIndex + 1) : '');
  for (const parameter of parameters) query.delete(parameter.key);
  for (const parameter of parameters) {
    if (!parameter.disabled) query.append(parameter.key, parameter.value);
  }
  const encoded = query.toString();
  return `${path}${encoded ? `?${encoded}` : ''}${fragment}`;
}
