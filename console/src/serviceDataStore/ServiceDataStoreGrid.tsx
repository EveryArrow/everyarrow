import { useEffect, useMemo, useState } from 'react';
import {
  type EveryArrowGridColumn,
  type EveryArrowGridEditor,
  type EveryArrowGridFilter,
  type EveryArrowGridSort,
} from '../components/EveryArrowGrid';
import { EADataWindow } from '../components/EADataWindow';
import { ServiceDataStore } from './ServiceDataStore';
import type {
  ServiceDataFilter,
  ServiceDataRow,
  ServiceDataStoreClient,
  ServiceDataStoreColumn,
  ServiceDataStoreDefinition,
} from './types';

interface ServiceDataStoreGridProps<T extends ServiceDataRow> {
  definition: ServiceDataStoreDefinition<T>;
  dataStore?: ServiceDataStore<T>;
  client?: ServiceDataStoreClient;
  retrieveOnMount?: boolean;
  retrieveParams?: ServiceDataRow;
  /** Enable for a retrieval service with the generated numbered-page contract. */
  serverPaging?: boolean;
  className?: string;
}

interface ServiceDataStoreRetriever<T extends ServiceDataRow> {
  retrieve(params?: ServiceDataRow, controller?: AbortController): Promise<T[]>;
}

interface ServiceDataStoreRetrievalObserver {
  onError(message: string): void;
  onSettled(): void;
}

export interface ServiceDataStoreRetrieval {
  completion: Promise<void>;
  cancel(): void;
}

export function beginServiceDataStoreRetrieval<T extends ServiceDataRow>(
  store: ServiceDataStoreRetriever<T>,
  params: ServiceDataRow | undefined,
  observer: ServiceDataStoreRetrievalObserver
): ServiceDataStoreRetrieval {
  const controller = new AbortController();
  let active = true;
  const completion = store
    .retrieve(params ?? {}, controller)
    .then(() => undefined)
    .catch((cause: unknown) => {
      if (active && !controller.signal.aborted) {
        observer.onError(
          cause instanceof Error ? cause.message : String(cause)
        );
      }
    })
    .finally(() => {
      if (active) observer.onSettled();
    });

  return {
    completion,
    cancel() {
      active = false;
      controller.abort();
    },
  };
}

export function ServiceDataStoreGrid<T extends ServiceDataRow>({
  definition,
  dataStore,
  client,
  retrieveOnMount = true,
  retrieveParams,
  serverPaging = false,
  className,
}: ServiceDataStoreGridProps<T>) {
  const store = useMemo(
    () => dataStore ?? new ServiceDataStore(definition, client),
    [client, dataStore, definition]
  );
  const [rows, setRows] = useState<T[]>(() => store.viewRows());
  const [loading, setLoading] = useState(retrieveOnMount);
  const [error, setError] = useState<string>();
  const [measuredSize, setMeasuredSize] = useState<number>();
  const waitingForMeasurement = serverPaging && measuredSize === undefined;
  const [pageRequest, setPageRequest] = useState<{
    base: ServiceDataRow | undefined;
    params: ServiceDataRow;
  }>({ base: retrieveParams, params: {} });
  const requestParams = useMemo(() => ({
    ...(serverPaging && measuredSize !== undefined ? { page: 1, page_size: measuredSize } : {}),
    ...retrieveParams,
    ...(pageRequest.base === retrieveParams ? pageRequest.params : {}),
  }), [retrieveParams, pageRequest, serverPaging, measuredSize]);
  const pagination = store.getPagination();
  const isServerPage = serverPaging || pagination !== undefined;
  const dirty = store.dirtyState();
  const hasChanges = dirty.inserted.length + dirty.updated.length + dirty.deleted.length > 0;
  const columns = useMemo(
    () => serviceDataStoreColumns<T>(definition.columns).map((column) =>
      isServerPage ? { ...column, sortable: false } : column),
    [definition.columns, isServerPage]
  );

  useEffect(
    () =>
      store.subscribe(() => {
        setRows(store.viewRows());
      }),
    [store]
  );

  useEffect(() => {
    if (!retrieveOnMount || waitingForMeasurement) return;
    setLoading(true);
    setError(undefined);
    const retrieval = beginServiceDataStoreRetrieval(store, requestParams, {
      onError: setError,
      onSettled: () => setLoading(false),
    });
    return retrieval.cancel;
  }, [retrieveOnMount, requestParams, store, waitingForMeasurement]);

  const initialSort: EveryArrowGridSort[] = store.getSort().map((sort) => ({
    field: sort.field,
    direction: sort.dir,
  }));
  const initialFilters: EveryArrowGridFilter[] = store
    .getFilters()
    .filter(
      (
        filter
      ): filter is ServiceDataFilter & {
        op: EveryArrowGridFilter['operator'];
      } => filter.op !== 'isEmpty' && filter.op !== 'isNotEmpty'
    )
    .map((filter) => ({
      field: filter.field,
      operator: filter.op,
      value: filter.value,
    }));

  return (
    <div className="min-h-0 w-full">
      {pagination && (
        <nav aria-label="Result pages" className="flex items-center justify-end gap-3 py-2">
          <button type="button" disabled={loading || hasChanges || !pagination.has_previous}
            onClick={() => setPageRequest({ base: retrieveParams, params: {
              ...requestParams, page: pagination.page - 1, page_size: pagination.page_size,
            } })}>Previous</button>
          <span>{pagination.total_items === 0 ? 'No rows' : `Page ${pagination.page} of ${pagination.total_pages} · ${pagination.total_items} rows`}</span>
          <button type="button" disabled={loading || hasChanges || !pagination.has_next}
            onClick={() => setPageRequest({ base: retrieveParams, params: {
              ...requestParams, page: pagination.page + 1, page_size: pagination.page_size,
            } })}>Next</button>
        </nav>
      )}
    <EADataWindow
      onFillSizeChange={(rowCount) => {
        if (!isServerPage || hasChanges) return;
        setMeasuredSize(rowCount);
        if (rowCount === (requestParams.page_size ?? pagination?.page_size)) return;
        setPageRequest({ base: retrieveParams, params: {
          ...requestParams, page: 1, page_size: rowCount,
        } });
      }}
      {...(isServerPage ? { pagination: false as const, searchable: false, filterMode: 'remote' as const, showHeaderFilters: true } : {})}
      ariaLabel={definition.name}
      className={className}
      data={rows}
      columns={columns}
      getRowId={(row) =>
        JSON.stringify(definition.key.map((field) => row[field]))
      }
      responsive="scroll"
      loading={loading}
      error={error}
      initialSort={isServerPage ? [] : initialSort}
      initialFilters={isServerPage ? [] : initialFilters}
      groupBy={store.getGroupBy()}
      onCellEdit={(row, field, value) =>
        store.update(row, { [field]: value } as Partial<T>)
      }
      onSortChange={(sorts) => {
        const next = sorts.map((sort) => ({
          field: sort.field,
          dir: sort.direction,
        }));
        if (JSON.stringify(next) !== JSON.stringify(store.getSort())) {
          store.setSort(next);
        }
      }}
      onFilterChange={(filters) => {
        if (isServerPage) {
          if (hasChanges) {
            setError('Save or discard edits before changing filters.');
            return;
          }
          const params: ServiceDataRow = { ...retrieveParams, page: 1, page_size: measuredSize ?? pagination?.page_size };
          for (const filter of filters) {
            if (filter.value !== '' && filter.value !== undefined) params[`filter.${filter.field}`] = filter.value;
          }
          setPageRequest({ base: retrieveParams, params });
          return;
        }
        const next: ServiceDataFilter[] = filters.map((filter) => ({
          field: filter.field,
          op: filter.operator,
          value: filter.value,
        }));
        if (JSON.stringify(next) !== JSON.stringify(store.getFilters())) {
          store.setFilter(next);
        }
      }}
    />
    </div>
  );
}

export function serviceDataStoreColumns<T extends ServiceDataRow>(
  columns: readonly ServiceDataStoreColumn[]
): EveryArrowGridColumn<T>[] {
  return columns.map((column) => {
    const mapped: EveryArrowGridColumn<T> = {
      field: column.field as keyof T & string,
      title: column.title,
      width: column.width,
      minWidth: column.minWidth,
      align: column.align,
      visible: column.visible,
      sortable: column.sortable,
      filterable: column.filterable,
      type:
        column.type === 'money'
          ? 'number'
          : column.type === 'string'
            ? 'text'
            : column.type,
      editor: serviceDataStoreEditor(column),
      className: column.styleToken
        ? `service-data-store-cell-${column.styleToken}`
        : undefined,
    };
    if (column.formatter === 'money') {
      mapped.renderCell = (_row, value) =>
        typeof value === 'number'
          ? new Intl.NumberFormat(undefined, {
              style: 'currency',
              currency: 'USD',
            }).format(value)
          : String(value ?? '');
    } else if (column.formatter === 'date') {
      mapped.renderCell = (_row, value) =>
        value ? new Date(String(value)).toLocaleString() : '';
    } else if (column.formatter === 'badge') {
      mapped.renderCell = (_row, value) => (
        <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-700">
          {String(value ?? '')}
        </span>
      );
    }
    return mapped;
  });
}

function serviceDataStoreEditor(
  column: ServiceDataStoreColumn
): EveryArrowGridEditor | undefined {
  if (column.editable === false || (!column.editable && !column.editor)) {
    return undefined;
  }
  switch (column.editor) {
    case 'number':
      return 'number';
    case 'date':
      return 'date';
    case 'checkbox':
      return 'boolean';
    case 'select':
    case 'input':
      return 'text';
    case undefined:
      return column.type === 'number' || column.type === 'money'
        ? 'number'
        : column.type === 'date'
          ? 'date'
          : column.type === 'boolean'
            ? 'boolean'
            : 'text';
    default:
      return undefined;
  }
}
