import { eventManagerDataStoreClient } from './eventManagerClient';
import {
  requireEveryArrowRows,
  type EveryArrowWritableDataStore,
} from '../data/EveryArrowDataStore';
import type {
  ServiceBinding,
  ServiceDataDirtyRow,
  ServiceDataDirtyState,
  ServiceDataFilter,
  ServiceDataGroup,
  ServiceDataPagination,
  ServiceDataRow,
  ServiceDataSaveFailure,
  ServiceDataSaveOperation,
  ServiceDataSaveResult,
  ServiceDataSaveSuccess,
  ServiceDataSort,
  ServiceDataStoreClient,
  ServiceDataStoreDefinition,
  ServiceDataStoreKeyInput,
} from './types';

type Listener = () => void;

export class ServiceDataStore<
  T extends ServiceDataRow,
> implements EveryArrowWritableDataStore<T, ServiceDataStoreKeyInput> {
  private readonly definition: ServiceDataStoreDefinition<T>;
  private readonly client: ServiceDataStoreClient;
  private readonly originalRows = new Map<string, T>();
  private readonly currentRows = new Map<string, T>();
  private readonly deletedRows = new Map<string, T>();
  private readonly insertedKeys = new Set<string>();
  private readonly updatedKeys = new Set<string>();
  private readonly listeners = new Set<Listener>();
  private filters: ServiceDataFilter[];
  private sorts: ServiceDataSort[];
  private groupFields: string[];
  private retrievalVersion = 0;
  private pagination: ServiceDataPagination | undefined;

  constructor(
    definition: ServiceDataStoreDefinition<T>,
    client: ServiceDataStoreClient = eventManagerDataStoreClient
  ) {
    validateDefinition(definition);

    this.definition = definition;
    this.client = client;
    this.filters = [...(definition.initialView?.filter ?? [])];
    this.sorts = [...(definition.initialView?.sort ?? [])];
    this.groupFields = [...(definition.initialView?.groupBy ?? [])];
  }

  getDefinition(): ServiceDataStoreDefinition<T> {
    return this.definition;
  }

  subscribe(listener: Listener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  load(controller: AbortController): Promise<readonly T[]> {
    return this.retrieve({}, controller);
  }

  async retrieve(
    params: ServiceDataRow = {},
    controller?: AbortController
  ): Promise<T[]> {
    controller?.signal.throwIfAborted();
    const version = ++this.retrievalVersion;
    const response = await this.retrieveResponse(params, controller, version);
    controller?.signal.throwIfAborted();
    if (version !== this.retrievalVersion) {
      throw new DOMException('Retrieval superseded by a newer request', 'AbortError');
    }
    const rows = coerceRows<T>(
      response,
      this.definition.services.retrieve.type
    );
    const pagination = readPagination(response, rows.length);

    // Validate the complete response before replacing the visible data or edits.
    const nextRows = new Map<string, T>();
    for (const row of rows) {
      const cloned = cloneRow(row);
      const key = this.rowKey(cloned);
      if (nextRows.has(key)) {
        throw new Error(`Retrieve response contains duplicate row key ${key}`);
      }
      nextRows.set(key, cloned);
    }

    this.originalRows.clear();
    this.currentRows.clear();
    this.deletedRows.clear();
    this.insertedKeys.clear();
    this.updatedKeys.clear();
    this.pagination = pagination;

    for (const [key, row] of nextRows) {
      this.originalRows.set(key, cloneRow(row));
      this.currentRows.set(key, row);
    }

    this.emitChange();
    return this.rows();
  }

  rows(): T[] {
    return [...this.currentRows.values()].map(cloneRow);
  }

  getPagination(): ServiceDataPagination | undefined {
    return this.pagination ? { ...this.pagination } : undefined;
  }

  private async retrieveResponse(
    params: ServiceDataRow,
    controller: AbortController | undefined,
    version: number
  ): Promise<unknown> {
    const binding = this.definition.services.retrieve;
    const effective = { ...binding.params, ...params };
    const maximum = pageSizeMaximum(binding.requestSchema);
    const size = effective.page_size;
    if (maximum === undefined || typeof size !== 'number' || size <= maximum) {
      return this.executeBinding(binding, effective, controller);
    }
    const page = effective.page ?? 1;
    if (!Number.isSafeInteger(size) || typeof page !== 'number' || !Number.isSafeInteger(page) || page < 1
      || !Number.isSafeInteger(page * size)) {
      throw new Error('Invalid requested data window');
    }
    const offset = (page - 1) * size;
    const firstPage = Math.floor(offset / maximum) + 1;
    const skip = offset % maximum;
    const collected: T[] = [];
    let total: number | undefined;
    for (let serverPage = firstPage; ; serverPage++) {
      controller?.signal.throwIfAborted();
      if (version !== this.retrievalVersion) throw new DOMException('Retrieval superseded', 'AbortError');
      const response = await this.executeBinding(binding, {
        ...effective, page: serverPage, page_size: maximum,
      }, controller);
      controller?.signal.throwIfAborted();
      if (version !== this.retrievalVersion) throw new DOMException('Retrieval superseded', 'AbortError');
      const rows = coerceRows<T>(response, binding.type);
      const pagination = readPagination(response, rows.length);
      if (!pagination || pagination.page !== serverPage || pagination.page_size !== maximum) {
        throw new Error('Retrieve response does not match the requested server page');
      }
      if (total !== undefined && total !== pagination.total_items) {
        throw new Error('Result count changed while filling the data window. Retrieve again.');
      }
      total = pagination.total_items;
      collected.push(...rows);
      if (collected.length >= skip + size || !pagination.has_next) break;
    }
    const totalPages = Math.ceil(total / size);
    return {
      data: collected.slice(skip, skip + size),
      pagination: {
        page, page_size: size, total_items: total, total_pages: totalPages,
        has_previous: page > 1, has_next: page < totalPages,
      },
    };
  }

  viewRows(): T[] {
    // A server page is already filtered and ordered across the full result set.
    if (this.pagination) return this.rows();
    const filtered = this.rows().filter((row) => this.matchesFilters(row));
    return sortRows(filtered, this.sorts);
  }

  groups(): ServiceDataGroup<T>[] {
    return groupRows(this.viewRows(), this.groupFields);
  }

  getFilters(): ServiceDataFilter[] {
    return [...this.filters];
  }

  setFilter(filters: ServiceDataFilter | ServiceDataFilter[] | null): void {
    this.filters = normalizeArray(filters);
    this.emitChange();
  }

  getSort(): ServiceDataSort[] {
    return [...this.sorts];
  }

  setSort(sorts: ServiceDataSort | ServiceDataSort[] | null): void {
    this.sorts = normalizeArray(sorts);
    this.emitChange();
  }

  getGroupBy(): string[] {
    return [...this.groupFields];
  }

  setGroup(groupBy: string | string[] | null): void {
    this.groupFields = normalizeArray(groupBy);
    this.emitChange();
  }

  clearViewState(): void {
    this.filters = [];
    this.sorts = [];
    this.groupFields = [];
    this.emitChange();
  }

  insert(row: T): void {
    const cloned = cloneRow(row);
    const key = this.rowKey(cloned);

    if (this.currentRows.has(key) || this.deletedRows.has(key)) {
      throw new Error(`Row with key ${key} already exists`);
    }

    this.currentRows.set(key, cloned);
    this.insertedKeys.add(key);
    this.emitChange();
  }

  update(keyInput: ServiceDataStoreKeyInput, patch: Partial<T>): void {
    const key = this.keyFromInput(keyInput);
    const existing = this.currentRows.get(key);

    if (!existing) {
      throw new Error(`Cannot update missing row with key ${key}`);
    }

    const next = {
      ...existing,
      ...patch,
    } as T;
    const nextKey = this.rowKey(next);

    if (nextKey !== key) {
      throw new Error('Updating key fields is not supported in v1');
    }

    this.currentRows.set(key, next);

    if (!this.insertedKeys.has(key)) {
      const original = this.originalRows.get(key);
      if (original && rowsEqual(original, next)) {
        this.updatedKeys.delete(key);
      } else {
        this.updatedKeys.add(key);
      }
    }

    this.emitChange();
  }

  delete(keyInput: ServiceDataStoreKeyInput): void {
    const key = this.keyFromInput(keyInput);
    const existing = this.currentRows.get(key);

    if (!existing) {
      throw new Error(`Cannot delete missing row with key ${key}`);
    }

    this.currentRows.delete(key);
    this.updatedKeys.delete(key);

    if (this.insertedKeys.has(key)) {
      this.insertedKeys.delete(key);
    } else {
      this.deletedRows.set(key, existing);
    }

    this.emitChange();
  }

  rejectChanges(): void {
    this.currentRows.clear();

    for (const [key, row] of this.originalRows) {
      this.currentRows.set(key, cloneRow(row));
    }

    this.deletedRows.clear();
    this.insertedKeys.clear();
    this.updatedKeys.clear();
    this.emitChange();
  }

  acceptChanges(): void {
    this.originalRows.clear();

    for (const [key, row] of this.currentRows) {
      this.originalRows.set(key, cloneRow(row));
    }

    this.deletedRows.clear();
    this.insertedKeys.clear();
    this.updatedKeys.clear();
    this.emitChange();
  }

  dirtyState(): ServiceDataDirtyState<T> {
    return {
      inserted: [...this.insertedKeys].map((key) => this.dirtyRow(key)),
      updated: [...this.updatedKeys].map((key) => this.dirtyRow(key)),
      deleted: [...this.deletedRows.keys()].map((key) => {
        const row = this.requireDeletedRow(key);
        return {
          key: this.keyObject(row),
          row: cloneRow(row),
          original: cloneRow(row),
        };
      }),
    };
  }

  async save(): Promise<ServiceDataSaveResult<T>> {
    const result: ServiceDataSaveResult<T> = {
      successes: [],
      failures: [],
    };

    await this.saveInsertedRows(result);
    await this.saveUpdatedRows(result);
    await this.saveDeletedRows(result);

    if (result.successes.length > 0) {
      this.emitChange();
    }

    return result;
  }

  private async saveInsertedRows(
    result: ServiceDataSaveResult<T>
  ): Promise<void> {
    const binding = this.definition.services.create;

    for (const key of [...this.insertedKeys]) {
      const row = this.requireCurrentRow(key);

      if (!binding) {
        result.failures.push(this.saveFailure('create', row, missingBinding()));
        continue;
      }

      try {
        const response = await this.executeBinding(binding, row);
        this.originalRows.set(key, cloneRow(row));
        this.insertedKeys.delete(key);
        result.successes.push(this.saveSuccess('create', row, response));
      } catch (error) {
        result.failures.push(this.saveFailure('create', row, error));
      }
    }
  }

  private async saveUpdatedRows(
    result: ServiceDataSaveResult<T>
  ): Promise<void> {
    const binding = this.definition.services.update;

    for (const key of [...this.updatedKeys]) {
      const row = this.requireCurrentRow(key);
      const original = this.originalRows.get(key);
      const changedFields = original ? diffRows(original, row) : row;

      if (!binding) {
        result.failures.push(this.saveFailure('update', row, missingBinding()));
        continue;
      }

      try {
        const response = await this.executeBinding(binding, {
          ...this.keyObject(row),
          ...changedFields,
        });
        this.originalRows.set(key, cloneRow(row));
        this.updatedKeys.delete(key);
        result.successes.push(this.saveSuccess('update', row, response));
      } catch (error) {
        result.failures.push(this.saveFailure('update', row, error));
      }
    }
  }

  private async saveDeletedRows(
    result: ServiceDataSaveResult<T>
  ): Promise<void> {
    const binding = this.definition.services.delete;

    for (const [key, row] of [...this.deletedRows]) {
      if (!binding) {
        result.failures.push(this.saveFailure('delete', row, missingBinding()));
        continue;
      }

      try {
        const response = await this.executeBinding(
          binding,
          this.keyObject(row)
        );
        this.deletedRows.delete(key);
        this.originalRows.delete(key);
        result.successes.push(this.saveSuccess('delete', row, response));
      } catch (error) {
        result.failures.push(this.saveFailure('delete', row, error));
      }
    }
  }

  private async executeBinding(
    binding: ServiceBinding,
    params: ServiceDataRow,
    controller?: AbortController
  ): Promise<unknown> {
    return this.client.execute(
      binding,
      {
        ...(binding.params ?? {}),
        ...params,
      },
      controller
    );
  }

  private dirtyRow(key: string): ServiceDataDirtyRow<T> {
    const row = this.requireCurrentRow(key);
    const original = this.originalRows.get(key);
    const dirty: ServiceDataDirtyRow<T> = {
      key: this.keyObject(row),
      row: cloneRow(row),
      changedFields: original ? diffRows(original, row) : cloneRow(row),
    };

    if (original) {
      dirty.original = cloneRow(original);
    }

    return dirty;
  }

  private saveSuccess(
    operation: ServiceDataSaveOperation,
    row: T,
    response: unknown
  ): ServiceDataSaveSuccess<T> {
    return {
      operation,
      key: this.keyObject(row),
      row: cloneRow(row),
      response,
    };
  }

  private saveFailure(
    operation: ServiceDataSaveOperation,
    row: T,
    error: unknown
  ): ServiceDataSaveFailure<T> {
    return {
      operation,
      key: this.keyObject(row),
      row: cloneRow(row),
      error: toError(error),
    };
  }

  private requireCurrentRow(key: string): T {
    const row = this.currentRows.get(key);

    if (!row) {
      throw new Error(`Missing current row for key ${key}`);
    }

    return row;
  }

  private requireDeletedRow(key: string): T {
    const row = this.deletedRows.get(key);

    if (!row) {
      throw new Error(`Missing deleted row for key ${key}`);
    }

    return row;
  }

  private keyFromInput(input: ServiceDataStoreKeyInput): string {
    if (!isRecord(input)) {
      if (this.definition.key.length !== 1) {
        throw new Error('Composite keys must be provided as an object');
      }

      return serializeKey([input]);
    }

    return this.rowKey(input);
  }

  private rowKey(row: ServiceDataRow): string {
    const values = this.definition.key.map((field) => {
      const value = row[field];

      if (value === undefined || value === null) {
        throw new Error(`Key field ${field} is required`);
      }

      return value;
    });

    return serializeKey(values);
  }

  private keyObject(row: ServiceDataRow): ServiceDataRow {
    return Object.fromEntries(
      this.definition.key.map((field) => [field, row[field]])
    );
  }

  private matchesFilters(row: T): boolean {
    return this.filters.every((filter) => matchesFilter(row, filter));
  }

  private emitChange(): void {
    for (const listener of this.listeners) {
      listener();
    }
  }
}

function validateDefinition<T extends ServiceDataRow>(
  definition: ServiceDataStoreDefinition<T>
): void {
  if (!definition.name.trim()) {
    throw new Error('DataStore name is required');
  }

  if (definition.key.length === 0) {
    throw new Error('At least one key field is required');
  }

  if (!definition.services.retrieve.type.trim()) {
    throw new Error('Retrieve service type is required');
  }
}

function coerceRows<T extends ServiceDataRow>(
  response: unknown,
  operation: string
): T[] {
  if (Array.isArray(response)) {
    return requireEveryArrowRows<T>(response, operation);
  }

  if (isRecord(response)) {
    if (Object.prototype.hasOwnProperty.call(response, 'pagination')) {
      return requireEveryArrowRows<T>(response.data, operation);
    }
    for (const key of ['rows', 'data', 'items']) {
      if (Object.prototype.hasOwnProperty.call(response, key)) {
        return requireEveryArrowRows<T>(response[key], operation);
      }
    }
  }

  return requireEveryArrowRows<T>(response, operation);
}

function pageSizeMaximum(schema: Record<string, unknown> | undefined): number | undefined {
  const properties = schema?.properties;
  if (!isRecord(properties) || !isRecord(properties.page_size)) return undefined;
  const maximum = properties.page_size.maximum;
  if (maximum === undefined) return undefined;
  if (typeof maximum !== 'number' || !Number.isSafeInteger(maximum) || maximum < 1) {
    throw new Error('Generated request schema has an invalid page_size maximum');
  }
  return maximum;
}

function readPagination(
  response: unknown,
  rowCount: number
): ServiceDataPagination | undefined {
  if (!isRecord(response) || !Object.prototype.hasOwnProperty.call(response, 'pagination')) {
    return undefined;
  }
  const value = response.pagination;
  if (!isRecord(value)) throw new Error('Retrieve response has invalid pagination');
  const integer = (name: string, minimum: number): number => {
    const field = value[name];
    if (typeof field !== 'number' || !Number.isSafeInteger(field) || field < minimum) {
      throw new Error(`Retrieve response has invalid pagination.${name}`);
    }
    return field;
  };
  const page = integer('page', 1);
  const pageSize = integer('page_size', 1);
  const totalItems = integer('total_items', 0);
  const totalPages = integer('total_pages', 0);
  const expectedRows = Math.min(pageSize, Math.max(0, totalItems - (page - 1) * pageSize));
  if (totalPages !== Math.ceil(totalItems / pageSize)
    || value.has_previous !== (page > 1)
    || value.has_next !== (page < totalPages)
    || rowCount !== expectedRows) {
    throw new Error('Retrieve response rows and pagination disagree');
  }
  return {
    page,
    page_size: pageSize,
    total_items: totalItems,
    total_pages: totalPages,
    has_previous: page > 1,
    has_next: page < totalPages,
  };
}

function cloneRow<T extends ServiceDataRow>(row: T): T {
  return structuredClone(row);
}

function rowsEqual(left: ServiceDataRow, right: ServiceDataRow): boolean {
  return stableStringify(left) === stableStringify(right);
}

function diffRows<T extends ServiceDataRow>(
  original: T,
  current: T
): Partial<T> {
  const diff: Partial<T> = {};

  for (const key of Object.keys(current)) {
    if (!valuesEqual(original[key], current[key])) {
      diff[key as keyof T] = current[key] as T[keyof T];
    }
  }

  return diff;
}

function valuesEqual(left: unknown, right: unknown): boolean {
  return stableStringify(left) === stableStringify(right);
}

function stableStringify(value: unknown): string {
  if (!isRecord(value)) {
    return JSON.stringify(value);
  }

  const sorted = Object.keys(value)
    .sort()
    .reduce<ServiceDataRow>((out, key) => {
      out[key] = value[key];
      return out;
    }, {});

  return JSON.stringify(sorted);
}

function serializeKey(values: unknown[]): string {
  return JSON.stringify(values);
}

function matchesFilter(
  row: ServiceDataRow,
  filter: ServiceDataFilter
): boolean {
  const value = row[filter.field];
  const expected = filter.value;

  switch (filter.op) {
    case 'equals':
      return valuesEqual(value, expected);
    case 'notEquals':
      return !valuesEqual(value, expected);
    case 'contains':
      return stringValue(value).includes(stringValue(expected));
    case 'startsWith':
      return stringValue(value).startsWith(stringValue(expected));
    case 'endsWith':
      return stringValue(value).endsWith(stringValue(expected));
    case 'gt':
      return comparableValue(value) > comparableValue(expected);
    case 'gte':
      return comparableValue(value) >= comparableValue(expected);
    case 'lt':
      return comparableValue(value) < comparableValue(expected);
    case 'lte':
      return comparableValue(value) <= comparableValue(expected);
    case 'isEmpty':
      return value === undefined || value === null || value === '';
    case 'isNotEmpty':
      return value !== undefined && value !== null && value !== '';
  }
}

function stringValue(value: unknown): string {
  return String(value ?? '').toLowerCase();
}

function comparableValue(value: unknown): number | string {
  if (typeof value === 'number') {
    return value;
  }

  if (typeof value === 'string') {
    const numeric = Number(value);
    return Number.isNaN(numeric) ? value.toLowerCase() : numeric;
  }

  if (value instanceof Date) {
    return value.getTime();
  }

  return String(value ?? '').toLowerCase();
}

function sortRows<T extends ServiceDataRow>(
  rows: T[],
  sorts: ServiceDataSort[]
): T[] {
  if (sorts.length === 0) {
    return rows;
  }

  return [...rows].sort((left, right) => {
    for (const sort of sorts) {
      const comparison = compareValues(left[sort.field], right[sort.field]);
      if (comparison !== 0) {
        return sort.dir === 'desc' ? -comparison : comparison;
      }
    }

    return 0;
  });
}

function compareValues(left: unknown, right: unknown): number {
  if (left === right) {
    return 0;
  }

  if (left === undefined || left === null) {
    return -1;
  }

  if (right === undefined || right === null) {
    return 1;
  }

  const normalizedLeft = comparableValue(left);
  const normalizedRight = comparableValue(right);

  if (normalizedLeft < normalizedRight) {
    return -1;
  }

  if (normalizedLeft > normalizedRight) {
    return 1;
  }

  return 0;
}

function groupRows<T extends ServiceDataRow>(
  rows: T[],
  groupFields: string[]
): ServiceDataGroup<T>[] {
  const [field, ...rest] = groupFields;

  if (!field) {
    return [];
  }

  const buckets = new Map<unknown, T[]>();

  for (const row of rows) {
    const key = row[field] ?? null;
    buckets.set(key, [...(buckets.get(key) ?? []), row]);
  }

  return [...buckets.entries()].map(([key, bucketRows]) => {
    const group: ServiceDataGroup<T> = {
      field,
      key,
      count: bucketRows.length,
      rows: bucketRows,
    };

    if (rest.length > 0) {
      group.children = groupRows(bucketRows, rest);
    }

    return group;
  });
}

function normalizeArray<T>(value: T | T[] | null): T[] {
  if (value === null) {
    return [];
  }

  return Array.isArray(value) ? value : [value];
}

function isRecord(value: unknown): value is ServiceDataRow {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function toError(error: unknown): Error {
  return error instanceof Error ? error : new Error(String(error));
}

function missingBinding(): Error {
  return new Error('Service binding is not configured');
}
