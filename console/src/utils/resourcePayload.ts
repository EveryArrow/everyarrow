import { unwrapResponse } from './unwrapResponse';
import type { Resource } from '../models/everyarrow/Resource';
import type { Field } from '../models/everyarrow/Field';

const RESOURCE_COLLECTION_KEYS = [
  'server_resources',
  'resources',
  'items',
  'rows',
] as const;

const FIELD_COLLECTION_KEYS = ['resource_fields', 'fields', 'columns'] as const;

const GENERIC_COLLECTION_KEYS = [
  'items',
  'rows',
  'results',
  'records',
] as const;

function extractErrorMessage(data: unknown): string | null {
  if (!data || typeof data !== 'object' || Array.isArray(data)) {
    return null;
  }

  const record = data as Record<string, unknown>;
  const nestedBody =
    record.body && typeof record.body === 'object' && !Array.isArray(record.body)
      ? (record.body as Record<string, unknown>)
      : null;

  const failed =
    record.success === false ||
    nestedBody?.success === false ||
    record.status === 'error' ||
    nestedBody?.status === 'error' ||
    typeof record.error === 'string' ||
    typeof nestedBody?.error === 'string';

  if (!failed) {
    return null;
  }

  const messageCandidates = [
    record.message,
    nestedBody?.message,
    record.error,
    nestedBody?.error,
  ];

  for (const candidate of messageCandidates) {
    if (typeof candidate === 'string' && candidate.trim()) {
      return candidate;
    }
  }

  return 'Backend request failed.';
}

export function unwrapArrayResponse<T>(
  res: unknown,
  preferredKeys: readonly string[] = []
): T[] {
  const data = unwrapResponse(res);
  const errorMessage = extractErrorMessage(data);

  if (errorMessage) {
    throw new Error(errorMessage);
  }

  if (Array.isArray(data)) {
    return data as T[];
  }

  if (!data || typeof data !== 'object') {
    return [];
  }

  const record = data as Record<string, unknown>;

  for (const key of [...preferredKeys, ...GENERIC_COLLECTION_KEYS]) {
    const value = record[key];
    if (Array.isArray(value)) {
      return value as T[];
    }
  }

  const arrayValues = Object.values(record).filter(Array.isArray);
  if (arrayValues.length === 1) {
    return arrayValues[0] as T[];
  }

  return [];
}

export function unwrapResourceList(res: unknown): Resource[] {
  return unwrapArrayResponse<Resource>(res, RESOURCE_COLLECTION_KEYS);
}

export function unwrapResourceFieldList(res: unknown): Field[] {
  return unwrapArrayResponse<Field>(res, FIELD_COLLECTION_KEYS);
}
