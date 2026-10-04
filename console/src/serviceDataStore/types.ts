export type ServiceDataRow = Record<string, unknown>;

/** Pagination returned by the generated Select All contract. */
export interface ServiceDataPagination {
  page: number;
  page_size: number;
  total_items: number;
  total_pages: number;
  has_previous: boolean;
  has_next: boolean;
}

export type ServiceDataStoreChannel = 'query' | 'event';

export interface ServiceBinding {
  type: string;
  channel?: ServiceDataStoreChannel;
  params?: ServiceDataRow;
  /** Canonical generated request schema, when available. */
  requestSchema?: Record<string, unknown>;
}

export type ServiceDataColumnType =
  | 'string'
  | 'number'
  | 'date'
  | 'boolean'
  | 'money';

export type ServiceDataColumnAlign = 'left' | 'center' | 'right';

export type ServiceDataColumnFormatter =
  | 'text'
  | 'money'
  | 'date'
  | 'checkbox'
  | 'badge';

export type ServiceDataColumnEditor =
  | 'input'
  | 'number'
  | 'date'
  | 'select'
  | 'checkbox';

export interface ServiceDataStoreColumn {
  field: string;
  title?: string;
  type?: ServiceDataColumnType;
  width?: number;
  minWidth?: number;
  align?: ServiceDataColumnAlign;
  visible?: boolean;
  editable?: boolean;
  sortable?: boolean;
  filterable?: boolean;
  groupable?: boolean;
  formatter?: ServiceDataColumnFormatter;
  editor?: ServiceDataColumnEditor;
  styleToken?: string;
}

export interface ServiceDataStoreServices {
  retrieve: ServiceBinding;
  create?: ServiceBinding;
  update?: ServiceBinding;
  delete?: ServiceBinding;
}

export type ServiceDataFilterOperator =
  | 'equals'
  | 'notEquals'
  | 'contains'
  | 'startsWith'
  | 'endsWith'
  | 'gt'
  | 'gte'
  | 'lt'
  | 'lte'
  | 'isEmpty'
  | 'isNotEmpty';

export interface ServiceDataFilter {
  field: string;
  op: ServiceDataFilterOperator;
  value?: unknown;
}

export interface ServiceDataSort {
  field: string;
  dir: 'asc' | 'desc';
}

export interface ServiceDataStoreInitialView {
  sort?: ServiceDataSort[];
  filter?: ServiceDataFilter[];
  groupBy?: string[];
}

export interface ServiceDataStoreDefinition<T extends ServiceDataRow> {
  name: string;
  key: Array<keyof T & string>;
  services: ServiceDataStoreServices;
  columns: ServiceDataStoreColumn[];
  initialView?: ServiceDataStoreInitialView;
}

export interface ServiceDataStoreClient {
  execute(
    binding: ServiceBinding,
    params: ServiceDataRow,
    controller?: AbortController
  ): Promise<unknown>;
}

export type ServiceDataStoreKeyInput =
  | string
  | number
  | boolean
  | ServiceDataRow;

export interface ServiceDataGroup<T extends ServiceDataRow> {
  field: string;
  key: unknown;
  count: number;
  rows: T[];
  children?: ServiceDataGroup<T>[];
}

export type ServiceDataRowState = 'clean' | 'inserted' | 'updated' | 'deleted';

export interface ServiceDataDirtyRow<T extends ServiceDataRow> {
  key: ServiceDataRow;
  row: T;
  original?: T;
  changedFields?: Partial<T>;
}

export interface ServiceDataDirtyState<T extends ServiceDataRow> {
  inserted: Array<ServiceDataDirtyRow<T>>;
  updated: Array<ServiceDataDirtyRow<T>>;
  deleted: Array<ServiceDataDirtyRow<T>>;
}

export type ServiceDataSaveOperation = 'create' | 'update' | 'delete';

export interface ServiceDataSaveSuccess<T extends ServiceDataRow> {
  operation: ServiceDataSaveOperation;
  key: ServiceDataRow;
  row: T;
  response: unknown;
}

export interface ServiceDataSaveFailure<T extends ServiceDataRow> {
  operation: ServiceDataSaveOperation;
  key: ServiceDataRow;
  row: T;
  error: Error;
}

export interface ServiceDataSaveResult<T extends ServiceDataRow> {
  successes: Array<ServiceDataSaveSuccess<T>>;
  failures: Array<ServiceDataSaveFailure<T>>;
}
