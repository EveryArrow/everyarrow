export type EveryArrowDataRow = Record<string, unknown>;
export type EveryArrowDataKey = string | number | Record<string, unknown>;

export interface EveryArrowDataStore<T extends object> {
  load(controller: AbortController): Promise<readonly T[]>;
}

export interface EveryArrowWritableDataStore<
  T extends object,
  TKey = EveryArrowDataKey,
> extends EveryArrowDataStore<T> {
  insert(row: T): T | void | Promise<T | void>;
  update(key: TKey, changes: Partial<T>): T | void | Promise<T | void>;
  delete(key: TKey): void | Promise<void>;
}

export function requireEveryArrowRows<T extends object>(
  value: unknown,
  operation: string
): T[] {
  if (!Array.isArray(value)) {
    throw new Error(`${operation} must return an array of rows`);
  }

  for (const row of value) {
    if (row === null || typeof row !== 'object' || Array.isArray(row)) {
      throw new Error(`${operation} returned a value that is not a row`);
    }
  }

  return value as T[];
}
