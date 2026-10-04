import {
  forwardRef,
  useEffect,
  useImperativeHandle,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type ReactNode,
} from 'react';
import { flushSync } from 'react-dom';
import { createRoot, type Root } from 'react-dom/client';
import { TabulatorFull as Tabulator } from 'tabulator-tables';
import 'tabulator-tables/dist/css/tabulator.min.css';
import './everyarrow-grid.css';

export type EveryArrowGridRow = Record<string, unknown>;

export type EveryArrowGridColumnType =
  | 'text'
  | 'number'
  | 'date'
  | 'datetime'
  | 'boolean';

export type EveryArrowGridEditor =
  | 'text'
  | 'number'
  | 'date'
  | 'boolean'
  | { type: 'select'; values: Array<string | number> };

export interface EveryArrowGridColumn<T extends object> {
  field: keyof T & string;
  title?: string | undefined;
  type?: EveryArrowGridColumnType | undefined;
  width?: number | undefined;
  minWidth?: number | undefined;
  visible?: boolean | undefined;
  sortable?: boolean | undefined;
  filterable?: boolean | undefined;
  frozen?: boolean | undefined;
  align?: 'left' | 'center' | 'right' | undefined;
  editor?: EveryArrowGridEditor | undefined;
  renderCell?: ((row: T, value: unknown) => ReactNode) | undefined;
  className?: string | undefined;
}

export interface EveryArrowGridSort {
  field: string;
  direction: 'asc' | 'desc';
}

export type EveryArrowGridFilterOperator =
  | 'equals'
  | 'notEquals'
  | 'contains'
  | 'startsWith'
  | 'endsWith'
  | 'gt'
  | 'gte'
  | 'lt'
  | 'lte';

export interface EveryArrowGridFilter {
  field: string;
  operator: EveryArrowGridFilterOperator;
  value?: unknown;
}

export interface EveryArrowGridPagination {
  pageSize: number;
  pageSizes?: number[];
}

export interface EveryArrowGridDataTree<T extends object> {
  childrenField: keyof T & string;
  elementField: keyof T & string;
  startExpanded?: boolean;
}

export interface EveryArrowGridHandle {
  clearSelection(): void;
  redraw(): void;
  refreshContent(): void;
  toggleDetail(rowId: string | number): void;
}

export interface EveryArrowGridProps<T extends object> {
  ariaLabel: string;
  data: readonly T[];
  columns: readonly EveryArrowGridColumn<T>[];
  getRowId: (row: T) => string | number;
  selection?: 'none' | 'single' | 'multiple';
  isRowSelectable?: ((row: T) => boolean) | undefined;
  selectedRowIds?: readonly (string | number)[] | undefined;
  showSelectionColumn?: boolean;
  searchable?: boolean;
  searchMode?: 'local' | 'remote';
  sortMode?: 'local' | 'remote';
  filterMode?: 'local' | 'remote';
  showHeaderFilters?: boolean;
  initialSort?: readonly EveryArrowGridSort[] | undefined;
  initialFilters?: readonly EveryArrowGridFilter[] | undefined;
  groupBy?: string | readonly string[] | undefined;
  dataTree?: EveryArrowGridDataTree<T> | undefined;
  pagination?: EveryArrowGridPagination | false;
  responsive?: 'collapse' | 'scroll';
  height?: number | string | undefined;
  minimumRowHeight?: number;
  loading?: boolean;
  error?: string | null | undefined;
  emptyMessage?: string;
  className?: string | undefined;
  onSelectionChange?: ((rows: T[]) => void) | undefined;
  onRowOpen?: ((row: T) => void) | undefined;
  onDataTreeRowExpanded?: ((row: T) => void) | undefined;
  renderDetail?: ((row: T) => ReactNode) | undefined;
  detailLabel?: string | undefined;
  detailRefreshKey?: string | number | undefined;
  onCellEdit?:
    | ((row: T, field: keyof T & string, value: unknown) => void)
    | undefined;
  onSortChange?: ((sorts: EveryArrowGridSort[]) => void) | undefined;
  onFilterChange?: ((filters: EveryArrowGridFilter[]) => void) | undefined;
  onSearchChange?: ((search: string) => void) | undefined;
}

interface TabulatorCell {
  getElement(): HTMLElement;
  getField(): string;
  getValue(): unknown;
  getRow(): TabulatorRow;
}

interface TabulatorSorter {
  field?: string;
  dir: 'asc' | 'desc';
  column?: { getField(): string };
}

interface TabulatorFilter {
  field: string;
  type: string | ((...args: unknown[]) => boolean);
  value?: unknown;
}

interface TabulatorRow {
  getCell(field: string): TabulatorCell | false;
  getData(): InternalGridRow;
  getElement(): HTMLElement;
  normalizeHeight(): void;
  reformat(): void;
  toggleSelect?(): void;
}

interface InternalGridRow extends EveryArrowGridRow {
  __everyArrowGridKey: string;
}

interface TabulatorInstance {
  getRows(range: 'active'): TabulatorRow[];
  destroy(): void;
  replaceData(data: InternalGridRow[]): Promise<void> | void;
  getSelectedData(): InternalGridRow[];
  deselectRow(): void;
  selectRow(keys: string[]): void;
  setFilter(filter: (row: InternalGridRow) => boolean): void;
  clearFilter(includeHeaderFilters?: boolean): void;
  redraw(force?: boolean): void;
  getRow(key: string): TabulatorRow | false;
  on(event: 'renderComplete', callback: () => void): void;
  on(event: 'tableBuilt', callback: () => void): void;
  on(event: 'rowSelected' | 'rowDeselected', callback: () => void): void;
  on(
    event: 'dataTreeRowExpanded' | 'dataTreeRowCollapsed',
    callback: (row: TabulatorRow) => void
  ): void;
  on(
    event: 'rowDblClick',
    callback: (event: MouseEvent, row: TabulatorRow) => void
  ): void;
  on(event: 'cellEdited', callback: (cell: TabulatorCell) => void): void;
  on(event: 'dataSorted', callback: (sorters: TabulatorSorter[]) => void): void;
  on(
    event: 'dataFiltered',
    callback: (filters: TabulatorFilter[]) => void
  ): void;
}

export function refreshExpandedEveryArrowGridDetails(
  table: Pick<TabulatorInstance, 'getRow'>,
  expandedRowKeys: ReadonlySet<string>
) {
  for (const key of expandedRowKeys) {
    const row = table.getRow(key);
    if (row) row.reformat();
  }
}

interface ReactCellRoots {
  render(container: HTMLElement, content: ReactNode): void;
  remove(container: HTMLElement): void;
  removeDisconnected(): void;
  destroy(): void;
}

const INTERNAL_KEY = '__everyArrowGridKey';

export function normalizeEveryArrowGridRowId(value: string | number): string {
  return `${typeof value}:${String(value)}`;
}

export function shouldEveryArrowGridPaginate(
  rowCount: number,
  pagination: EveryArrowGridPagination | false
): boolean {
  return pagination !== false && rowCount > pagination.pageSize;
}

export function prepareEveryArrowGridData<T extends object>(
  data: readonly T[],
  getRowId: (row: T) => string | number,
  childrenField?: keyof T & string
): { rows: InternalGridRow[]; rowById: Map<string, T> } {
  const rowById = new Map<string, T>();

  const decorate = (row: T): InternalGridRow => {
    const key = normalizeEveryArrowGridRowId(getRowId(row));
    if (rowById.has(key)) {
      throw new Error(`EveryArrowGrid row id must be unique: ${key}`);
    }
    rowById.set(key, row);

    const decorated = { ...row, [INTERNAL_KEY]: key } as InternalGridRow;
    if (childrenField) {
      const children = row[childrenField];
      if (Array.isArray(children)) {
        decorated[childrenField] = children.map((child) =>
          decorate(child as T)
        );
      }
    }
    return decorated;
  };

  return { rows: data.map(decorate), rowById };
}

function createReactCellRoots(): ReactCellRoots {
  const roots = new Map<HTMLElement, Root>();
  const scheduleUnmount = (root: Root) => {
    queueMicrotask(() => root.unmount());
  };
  const scheduleUnmountIfStillDisconnected = (
    container: HTMLElement,
    root: Root
  ) => {
    queueMicrotask(() => {
      // Tabulator temporarily detaches and then reuses cells while it redraws
      // a data tree or virtualized viewport. Do not unmount a React root that
      // has been reconnected before this cleanup turn runs.
      if (container.isConnected || roots.get(container) !== root) return;
      roots.delete(container);
      root.unmount();
    });
  };

  return {
    render(container, content) {
      let root = roots.get(container);
      if (!root) {
        root = createRoot(container);
        roots.set(container, root);
      }
      // Tabulator measures rows immediately after formatter callbacks. Commit
      // React cell content before the shared row-height normalization runs.
      flushSync(() => root.render(content));
    },
    removeDisconnected() {
      for (const [container, root] of roots) {
        if (!container.isConnected) {
          scheduleUnmountIfStillDisconnected(container, root);
        }
      }
    },
    remove(container) {
      const root = roots.get(container);
      roots.delete(container);
      if (root) scheduleUnmount(root);
    },
    destroy() {
      const mountedRoots = [...roots.values()];
      roots.clear();
      for (const root of mountedRoots) scheduleUnmount(root);
    },
  };
}

export function everyArrowGridTitleFromField(field: string): string {
  return field
    .replace(/[_-]+/g, ' ')
    .replace(/\b\w/g, (letter) => letter.toUpperCase());
}

export function everyArrowGridSorterFor(
  type?: EveryArrowGridColumnType
): string | undefined {
  switch (type) {
    case 'number':
      return 'number';
    case 'date':
    case 'datetime':
      return 'datetime';
    case 'boolean':
      return 'boolean';
    default:
      return undefined;
  }
}

export function everyArrowGridHeaderFilterFor<T extends object>(
  column: EveryArrowGridColumn<T>
): string | boolean {
  if (column.filterable === false) {
    return false;
  }
  if (column.type === 'boolean') {
    return 'tickCross';
  }
  if (column.type === 'number') {
    return 'number';
  }
  return 'input';
}

export function everyArrowGridEditorFor(
  editor?: EveryArrowGridEditor
): string | false | undefined {
  if (!editor) {
    return false;
  }
  if (typeof editor === 'object') {
    return 'list';
  }
  switch (editor) {
    case 'text':
      return 'input';
    case 'boolean':
      return 'tickCross';
    default:
      return editor;
  }
}

export function everyArrowGridDetailToggleText(
  expanded: boolean,
  label = 'details'
): string {
  return `${expanded ? 'Hide' : 'Show'} ${label}`;
}

export const EveryArrowGrid = forwardRef(function EveryArrowGrid<
  T extends object,
>(
  {
    ariaLabel,
    data,
    columns,
    getRowId,
    selection = 'none',
    isRowSelectable,
    selectedRowIds,
    showSelectionColumn = false,
    searchable = false,
    searchMode = 'local',
    sortMode = 'local',
    filterMode = 'local',
    showHeaderFilters = true,
    initialSort = [],
    initialFilters = [],
    groupBy,
    dataTree,
    pagination = { pageSize: 10, pageSizes: [10, 25, 50, 100] },
    responsive = 'collapse',
    height,
    minimumRowHeight,
    loading = false,
    error,
    emptyMessage = 'No records found',
    className,
    onSelectionChange,
    onRowOpen,
    onDataTreeRowExpanded,
    renderDetail,
    detailLabel,
    detailRefreshKey,
    onCellEdit,
    onSortChange,
    onFilterChange,
    onSearchChange,
  }: EveryArrowGridProps<T>,
  forwardedRef: React.ForwardedRef<EveryArrowGridHandle>
) {
  const hostRef = useRef<HTMLDivElement | null>(null);
  const tableRef = useRef<TabulatorInstance | null>(null);
  const tableBuiltRef = useRef(false);
  const appliedDataRef = useRef<InternalGridRow[] | null>(null);
  const pendingDataRef = useRef<InternalGridRow[] | null>(null);
  const toggleDetailRef = useRef<(rowId: string | number) => void>(() => {});
  const refreshContentRef = useRef<() => void>(() => {});
  const updateHeaderSelectionRef = useRef<() => void>(() => {});
  const syncingSelectionRef = useRef(false);
  const [searchText, setSearchText] = useState('');
  const rowByIdRef = useRef(new Map<string, T>());
  const expandedDetailRowKeysRef = useRef(new Set<string>());
  const expandedTreeRowKeysRef = useRef(new Set<string>());
  const callbacksRef = useRef({
    onSelectionChange,
    onRowOpen,
    onDataTreeRowExpanded,
    onCellEdit,
    renderDetail,
    onSortChange,
    onFilterChange,
    onSearchChange,
  });
  callbacksRef.current = {
    onSelectionChange,
    onRowOpen,
    onDataTreeRowExpanded,
    onCellEdit,
    renderDetail,
    onSortChange,
    onFilterChange,
    onSearchChange,
  };
  const hasDetails = renderDetail !== undefined;
  const paginationRequested = pagination !== false;
  const pageSize = paginationRequested ? pagination.pageSize : undefined;
  const pageSizes = paginationRequested ? pagination.pageSizes : undefined;
  const paginationEnabled = shouldEveryArrowGridPaginate(
    data.length,
    pagination
  );
  const pageSizesKey = pageSizes?.join(',') ?? '';
  const initialSortKey = JSON.stringify(initialSort);
  const initialFiltersKey = JSON.stringify(initialFilters);
  const groupByKey = Array.isArray(groupBy)
    ? groupBy.join('\u0000')
    : (groupBy ?? '');
  const dataTreeKey = dataTree
    ? `${dataTree.childrenField}\u0000${dataTree.elementField}\u0000${Boolean(dataTree.startExpanded)}`
    : '';
  const selectedRowKeys = (selectedRowIds ?? []).map(
    normalizeEveryArrowGridRowId
  );
  const selectedRowKeysKey = selectedRowKeys.join('\u0000');
  const selectedRowKeysRef = useRef(selectedRowKeys);
  selectedRowKeysRef.current = selectedRowKeys;

  const internalData = useMemo(() => {
    const { rows, rowById } = prepareEveryArrowGridData(
      data,
      getRowId,
      dataTree?.childrenField
    );
    rowByIdRef.current = rowById;
    return rows;
  }, [data, dataTree?.childrenField, getRowId]);

  useImperativeHandle(
    forwardedRef,
    () => ({
      clearSelection: () => tableRef.current?.deselectRow(),
      refreshContent: () => { if (tableBuiltRef.current) refreshContentRef.current(); },
      redraw: () => {
        if (tableBuiltRef.current) tableRef.current?.redraw(true);
      },
      toggleDetail: (rowId) => toggleDetailRef.current(rowId),
    }),
    []
  );

  useEffect(() => {
    if (!hostRef.current) {
      return undefined;
    }

    const reactCells = createReactCellRoots();
    const rowsPendingHeightNormalization = new Set<TabulatorRow>();
    let heightNormalizationFrame: number | null = null;
    const scheduleRowHeightNormalization = (row: TabulatorRow) => {
      rowsPendingHeightNormalization.add(row);
      if (heightNormalizationFrame !== null) return;

      heightNormalizationFrame = window.requestAnimationFrame(() => {
        heightNormalizationFrame = null;
        const pendingRows = [...rowsPendingHeightNormalization];
        rowsPendingHeightNormalization.clear();
        for (const pendingRow of pendingRows) {
          if (pendingRow.getElement().isConnected) pendingRow.normalizeHeight();
        }
      });
    };
    const expandedRows = expandedDetailRowKeysRef.current;
    const toggleDetailByKey = (key: string) => {
      const row = tableRef.current?.getRow(key);
      if (!row) return;
      if (expandedRows.has(key)) expandedRows.delete(key);
      else expandedRows.add(key);
      row.reformat();
    };
    const toggleDetail = (rowId: string | number) =>
      toggleDetailByKey(normalizeEveryArrowGridRowId(rowId));
    toggleDetailRef.current = toggleDetail;
    const tableColumns: Array<Record<string, unknown>> = columns.map(
      (column) => {
        const config: Record<string, unknown> = {
          title: column.title ?? everyArrowGridTitleFromField(column.field),
          field: column.field,
          visible: column.visible ?? true,
          headerSort: column.sortable ?? true,
          headerFilter: showHeaderFilters
            ? everyArrowGridHeaderFilterFor(column)
            : false,
          frozen: column.frozen ?? false,
          hozAlign: column.align,
          vertAlign: 'middle',
          // Tabulator's remote mode requires an Ajax data source and clears
          // externally supplied rows when it reloads. EADataStore owns remote
          // retrieval, so retain Tabulator's interaction events while making
          // its local sort a no-op.
          sorter:
            sortMode === 'remote' && (column.sortable ?? true)
              ? () => 0
              : everyArrowGridSorterFor(column.type),
          editor: everyArrowGridEditorFor(column.editor),
          cssClass: column.className,
        };

        if (column.width !== undefined) config.width = column.width;
        if (column.minWidth !== undefined) config.minWidth = column.minWidth;
        if (filterMode === 'remote' && config.headerFilter !== false) {
          // Keep the header editor and its events, but let EADataStore apply
          // the filter to the complete server-side data set.
          config.headerFilterFunc = () => true;
        }
        if (typeof column.editor === 'object') {
          config.editorParams = { values: column.editor.values };
        }
        if (column.type === 'boolean' && !column.renderCell) {
          config.formatter = 'tickCross';
        }
        if (column.renderCell) {
          config.formatter = (
            cell: TabulatorCell,
            _formatterParams: unknown,
            onRendered: (callback: () => void) => void
          ) => {
            const container = document.createElement('div');
            const tabulatorRow = cell.getRow();
            const key = tabulatorRow.getData()[INTERNAL_KEY];
            const row = rowByIdRef.current.get(key);
            if (row) {
              const content = column.renderCell?.(row, cell.getValue());
              onRendered(() => {
                reactCells.render(container, content);
                scheduleRowHeightNormalization(tabulatorRow);
              });
            }
            return container;
          };
        }
        return config;
      }
    );

    if (hasDetails) {
      tableColumns.unshift({
        title: detailLabel ?? '',
        field: '__everyArrowGridDetail',
        width: detailLabel ? 132 : 48,
        minWidth: detailLabel ? 132 : 48,
        frozen: true,
        headerSort: false,
        headerFilter: false,
        hozAlign: 'center',
        formatter: (cell: TabulatorCell) => {
          const key = cell.getRow().getData()[INTERNAL_KEY];
          const expanded = expandedRows.has(key);
          const button = document.createElement('button');
          button.type = 'button';
          button.className = 'everyarrow-grid-detail-toggle';
          button.setAttribute('aria-expanded', String(expanded));
          button.textContent = detailLabel
            ? `${expanded ? '▾' : '▸'} ${everyArrowGridDetailToggleText(
                expanded,
                detailLabel.toLowerCase()
              )}`
            : expanded
              ? '▾'
              : '▸';

          const stopRowSelection = (event: Event) => event.stopPropagation();
          button.addEventListener('pointerdown', stopRowSelection);
          button.addEventListener('mousedown', stopRowSelection);
          button.addEventListener('click', (event) => {
            event.preventDefault();
            event.stopPropagation();
            toggleDetailByKey(key);
          });
          return button;
        },
      });
    }

    let headerCheckbox: HTMLInputElement | undefined;
    const selectableKeys = () => Array.from(rowByIdRef.current.entries())
      .filter(([, row]) => isRowSelectable?.(row) ?? true)
      .map(([key]) => key);
    const updateHeaderSelection = () => {
      if (!headerCheckbox) return;
      const keys = selectableKeys();
      const selected = new Set((tableRef.current?.getSelectedData() ?? []).map(row => row[INTERNAL_KEY]));
      const count = keys.filter(key => selected.has(key)).length;
      headerCheckbox.checked = keys.length > 0 && count === keys.length;
      headerCheckbox.indeterminate = count > 0 && count < keys.length;
      headerCheckbox.disabled = keys.length === 0;
    };
    updateHeaderSelectionRef.current = updateHeaderSelection;
    if (showSelectionColumn && selection !== 'none') {
      tableColumns.unshift({
        title: '',
        field: '__everyArrowGridSelection',
        width: 48,
        minWidth: 48,
        frozen: true,
        headerSort: false,
        headerFilter: false,
        hozAlign: 'center',
        formatter: 'rowSelection',
        titleFormatter: selection === 'multiple' ? () => {
          const checkbox = document.createElement('input');
          checkbox.type = 'checkbox';
          checkbox.setAttribute('aria-label', 'Select all rows');
          headerCheckbox = checkbox;
          checkbox.addEventListener('click', event => event.stopPropagation());
          checkbox.addEventListener('change', () => {
            const table = tableRef.current;
            if (!table || !tableBuiltRef.current) return;
            syncingSelectionRef.current = true;
            try {
              if (checkbox.checked) table.selectRow(selectableKeys());
              else table.deselectRow();
            } finally {
              syncingSelectionRef.current = false;
            }
            updateHeaderSelection();
            callbacksRef.current.onSelectionChange?.(selectedRows());
          });
          return checkbox;
        } : undefined,
      });
    }

    const selectedRows = () =>
      (tableRef.current?.getSelectedData() ?? [])
        .map((row) => rowByIdRef.current.get(row[INTERNAL_KEY]))
        .filter((row): row is T => row !== undefined);

    const options: Record<string, unknown> = {
      data: internalData,
      index: INTERNAL_KEY,
      columns: tableColumns,
      layout: responsive === 'scroll' ? 'fitDataStretch' : 'fitColumns',
      responsiveLayout: responsive === 'collapse' ? 'collapse' : false,
      selectableRows:
        selection === 'none' ? false : selection === 'single' ? 1 : true,
      selectableRowsCheck: (row: { getData(): InternalGridRow }) => {
        const source = rowByIdRef.current.get(row.getData()[INTERNAL_KEY]);
        return source !== undefined && (isRowSelectable?.(source) ?? true);
      },
      placeholder: emptyMessage,
      movableColumns: true,
      resizableColumnFit: true,
    };

    if (initialSort.length > 0) {
      options.initialSort = initialSort.map((sort) => ({
        column: sort.field,
        dir: sort.direction,
      }));
    }
    if (initialFilters.length > 0) {
      options.initialFilter = initialFilters.map((filter) => ({
        field: filter.field,
        type: tabulatorFilterType(filter.operator),
        value: filter.value,
      }));
    }
    if (groupByKey) {
      options.groupBy = Array.isArray(groupBy) ? [...groupBy] : groupBy;
      options.groupStartOpen = true;
    }
    if (dataTree) {
      options.dataTree = true;
      options.dataTreeChildField = dataTree.childrenField;
      options.dataTreeElementColumn = dataTree.elementField;
      options.dataTreeStartExpanded = (row: TabulatorRow) =>
        Boolean(dataTree.startExpanded) ||
        expandedTreeRowKeysRef.current.has(row.getData()[INTERNAL_KEY]);
    }

    if (hasDetails) {
      options.rowFormatter = (row: TabulatorRow) => {
        const rowElement = row.getElement();
        const existing = rowElement.querySelector<HTMLElement>(
          ':scope > .everyarrow-grid-detail'
        );
        const key = row.getData()[INTERNAL_KEY];

        if (!expandedRows.has(key)) {
          if (existing) {
            reactCells.remove(existing);
            existing.remove();
          }
          return;
        }

        const sourceRow = rowByIdRef.current.get(key);
        if (!sourceRow) return;
        const detail = existing ?? document.createElement('div');
        detail.className = 'everyarrow-grid-detail';
        if (!existing) {
          const stopParentRowSelection = (event: Event) =>
            event.stopPropagation();
          detail.addEventListener('pointerdown', stopParentRowSelection);
          detail.addEventListener('mousedown', stopParentRowSelection);
          detail.addEventListener('click', stopParentRowSelection);
          rowElement.appendChild(detail);
        }
        reactCells.render(
          detail,
          callbacksRef.current.renderDetail?.(sourceRow)
        );
        row.normalizeHeight();
      };
    }

    const formatDetails = options.rowFormatter as ((row: TabulatorRow) => void) | undefined;
    options.rowFormatter = (row: TabulatorRow) => {
      const source = rowByIdRef.current.get(row.getData()[INTERNAL_KEY]);
      const allowed = source !== undefined && (isRowSelectable?.(source) ?? true);
      const checkbox = row.getElement().querySelector<HTMLInputElement>('input[aria-label="Select Row"]');
      if (checkbox) {
        checkbox.disabled = !allowed;
        if (!allowed) checkbox.checked = false;
      }
      formatDetails?.(row);
    };

    if (height !== undefined) options.height = height;
    if (paginationEnabled) {
      options.pagination = true;
      options.paginationMode = 'local';
      options.paginationSize = pageSize;
      options.paginationSizeSelector = pageSizes;
    }

    const table = new Tabulator(
      hostRef.current,
      options
    ) as unknown as TabulatorInstance;
    tableRef.current = table;
    const host = hostRef.current;
    let rangeAnchor: string | undefined;
    const selectionRow = (event: MouseEvent) => {
      const target = event.target;
      if (selection !== 'multiple' || !(target instanceof Element)
        || target.closest('.everyarrow-grid-detail, button, a, select, textarea, input:not([aria-label="Select Row"])')) return undefined;
      return table.getRows('active').find(row => {
        const source = rowByIdRef.current.get(row.getData()[INTERNAL_KEY]);
        return row.getElement() === target.closest('.tabulator-row') &&
          source !== undefined && (isRowSelectable?.(source) ?? true);
      });
    };
    const rangeMouseDown = (event: MouseEvent) => {
      if (event.shiftKey && selectionRow(event)) event.stopPropagation();
    };
    const rangeClick = (event: MouseEvent) => {
      const row = selectionRow(event);
      if (!row) return;
      const key = row.getData()[INTERNAL_KEY];
      if (!event.shiftKey) { rangeAnchor = key; return; }
      const displayed = table.getRows('active');
      const anchorIndex = displayed.findIndex(item => item.getData()[INTERNAL_KEY] === rangeAnchor);
      if (anchorIndex < 0) { rangeAnchor = key; return; }
      const rowIndex = displayed.indexOf(row);
      const keys = displayed.slice(Math.min(anchorIndex, rowIndex), Math.max(anchorIndex, rowIndex) + 1)
        .map(item => item.getData()[INTERNAL_KEY])
        .filter(id => { const source = rowByIdRef.current.get(id); return source !== undefined && (isRowSelectable?.(source) ?? true); });
      event.preventDefault();
      event.stopPropagation();
      syncingSelectionRef.current = true;
      try { table.selectRow(keys); } finally { syncingSelectionRef.current = false; }
      updateHeaderSelection();
      callbacksRef.current.onSelectionChange?.(selectedRows());
      // Canceled native checkbox clicks restore their previous checked value after dispatch.
      if (event.target instanceof HTMLInputElement) {
        const checkbox = event.target;
        queueMicrotask(() => {
          if (tableRef.current === table) checkbox.checked = table.getSelectedData().some(item => item[INTERNAL_KEY] === key);
        });
      }
    };
    host.addEventListener('mousedown', rangeMouseDown, true);
    host.addEventListener('click', rangeClick, true);
    refreshContentRef.current = () => {
      for (const row of table.getRows('active')) {
        if (!row.getElement().isConnected) continue;
        const source = rowByIdRef.current.get(row.getData()[INTERNAL_KEY]);
        if (!source) continue;
        for (const column of columns) {
          if (!column.renderCell) continue;
          const cell = row.getCell(column.field);
          const container = cell && cell.getElement().firstElementChild;
          if (container instanceof HTMLElement) reactCells.render(container, column.renderCell(source, cell && cell.getValue()));
        }
        const detail = row.getElement().querySelector<HTMLElement>(':scope > .everyarrow-grid-detail');
        if (detail) reactCells.render(detail, callbacksRef.current.renderDetail?.(source));
        scheduleRowHeightNormalization(row);
      }
    };
    appliedDataRef.current = internalData;
    pendingDataRef.current = null;
    tableBuiltRef.current = false;
    const syncSelection = () => {
      syncingSelectionRef.current = true;
      table.deselectRow();
      if (selectedRowKeysRef.current.length > 0) {
        table.selectRow(selectedRowKeysRef.current);
      }
      syncingSelectionRef.current = false;
      updateHeaderSelection();
    };
    const applyData = (rows: InternalGridRow[]) => {
      appliedDataRef.current = rows;
      void Promise.resolve(table.replaceData(rows)).then(syncSelection);
    };
    table.on('tableBuilt', () => {
      tableBuiltRef.current = true;
      const pending = pendingDataRef.current;
      pendingDataRef.current = null;
      if (pending && pending !== appliedDataRef.current) applyData(pending);
      else syncSelection();
    });
    table.on('renderComplete', () => reactCells.removeDisconnected());
    table.on('rowSelected', () => {
      updateHeaderSelection();
      if (!syncingSelectionRef.current) {
        callbacksRef.current.onSelectionChange?.(selectedRows());
      }
    });
    table.on('rowDeselected', () => {
      updateHeaderSelection();
      if (!syncingSelectionRef.current) {
        callbacksRef.current.onSelectionChange?.(selectedRows());
      }
    });
    table.on('dataTreeRowExpanded', (row: TabulatorRow) => {
      const key = row.getData()[INTERNAL_KEY];
      expandedTreeRowKeysRef.current.add(key);
      const sourceRow = rowByIdRef.current.get(key);
      if (sourceRow) callbacksRef.current.onDataTreeRowExpanded?.(sourceRow);
    });
    table.on('dataTreeRowCollapsed', (row: TabulatorRow) => {
      const key = row.getData()[INTERNAL_KEY];
      expandedTreeRowKeysRef.current.delete(key);
    });
    table.on('rowDblClick', (_event: MouseEvent, row: TabulatorRow) => {
      const selected = rowByIdRef.current.get(row.getData()[INTERNAL_KEY]);
      if (selected) callbacksRef.current.onRowOpen?.(selected);
    });
    table.on('cellEdited', (cell: TabulatorCell) => {
      const row = rowByIdRef.current.get(cell.getRow().getData()[INTERNAL_KEY]);
      if (row) {
        callbacksRef.current.onCellEdit?.(
          row,
          cell.getField() as keyof T & string,
          cell.getValue()
        );
      }
    });
    const publishSort = (sorters: TabulatorSorter[]) =>
      callbacksRef.current.onSortChange?.(
        sorters
          .map((sorter) => ({
            field: sorter.field ?? sorter.column?.getField() ?? '',
            direction: sorter.dir,
          }))
          .filter((sorter) => sorter.field !== '')
      );
    const publishFilters = (filters: TabulatorFilter[]) =>
      callbacksRef.current.onFilterChange?.(
        filters
          .map((filter) => everyArrowFilterFromTabulator(filter, filterMode))
          .filter(
            (filter): filter is EveryArrowGridFilter => filter !== undefined
          )
      );
    table.on('dataSorted', publishSort);
    table.on('dataFiltered', publishFilters);

    return () => {
      const table = tableRef.current;
      syncingSelectionRef.current = true;
      tableRef.current = null;
      tableBuiltRef.current = false;
      appliedDataRef.current = null;
      pendingDataRef.current = null;
      host.removeEventListener('mousedown', rangeMouseDown, true);
      host.removeEventListener('click', rangeClick, true);
      refreshContentRef.current = () => {};
      updateHeaderSelectionRef.current = () => {};
      table?.destroy();
      if (heightNormalizationFrame !== null) {
        window.cancelAnimationFrame(heightNormalizationFrame);
      }
      rowsPendingHeightNormalization.clear();
      toggleDetailRef.current = () => {};
      reactCells.destroy();
      syncingSelectionRef.current = false;
    };
  }, [
    columns,
    dataTreeKey,
    detailLabel,
    emptyMessage,
    height,
    hasDetails,
    initialFiltersKey,
    initialSortKey,
    groupByKey,
    pageSize,
    pageSizesKey,
    paginationEnabled,
    responsive,
    sortMode,
    filterMode,
    showHeaderFilters,
    showSelectionColumn,
    selection,
    isRowSelectable,
  ]);

  useEffect(() => {
    const table = tableRef.current;
    if (!table) return;
    if (appliedDataRef.current === internalData) return;
    if (!tableBuiltRef.current) {
      pendingDataRef.current = internalData;
      return;
    }
    appliedDataRef.current = internalData;
    void Promise.resolve(table.replaceData(internalData)).then(() => {
      if (tableRef.current !== table || !tableBuiltRef.current) return;
      syncingSelectionRef.current = true;
      table.deselectRow();
      if (selectedRowKeysRef.current.length > 0) {
        table.selectRow(selectedRowKeysRef.current);
      }
      syncingSelectionRef.current = false;
      updateHeaderSelectionRef.current();
    });
  }, [internalData]);

  useEffect(() => {
    const table = tableRef.current;
    if (!table || !tableBuiltRef.current) return;
    const keys = selectedRowKeysKey ? selectedRowKeysKey.split('\u0000') : [];
    syncingSelectionRef.current = true;
    table.deselectRow();
    if (keys.length > 0) table.selectRow(keys);
    syncingSelectionRef.current = false;
    updateHeaderSelectionRef.current();
  }, [selectedRowKeysKey]);

  useEffect(() => {
    const table = tableRef.current;
    if (!table || !tableBuiltRef.current || detailRefreshKey === undefined) {
      return;
    }
    refreshExpandedEveryArrowGridDetails(
      table,
      expandedDetailRowKeysRef.current
    );
  }, [detailRefreshKey]);

  useEffect(() => {
    const table = tableRef.current;
    if (!table || !searchable) return;
    const term = searchText.trim().toLowerCase();
    if (searchMode === 'remote') {
      callbacksRef.current.onSearchChange?.(searchText.trim());
      return;
    }
    if (!term) {
      table.clearFilter(false);
      return;
    }
    table.setFilter((row) =>
      Object.entries(row).some(
        ([field, value]) =>
          field !== INTERNAL_KEY &&
          String(value ?? '')
            .toLowerCase()
            .includes(term)
      )
    );
  }, [searchMode, searchText, searchable]);

  return (
    <div
      className={`everyarrow-grid relative min-w-0 ${className ?? ''}`}
      aria-label={ariaLabel}
      style={
        minimumRowHeight === undefined
          ? undefined
          : ({
              '--ea-grid-row-min-height': `${minimumRowHeight}px`,
            } as CSSProperties)
      }
    >
      {searchable ? (
        <div className="mb-2 flex justify-end">
          <label className="sr-only" htmlFor={`${ariaLabel}-grid-search`}>
            Search {ariaLabel}
          </label>
          <input
            id={`${ariaLabel}-grid-search`}
            type="search"
            value={searchText}
            placeholder="Search..."
            onChange={(event) => setSearchText(event.target.value)}
            className="h-9 w-full max-w-xs rounded-md border border-slate-300 bg-white px-3 text-sm"
          />
        </div>
      ) : null}
      <div ref={hostRef} />
      {loading ? (
        <div
          className="absolute inset-0 z-10 flex items-center justify-center bg-white/80 text-sm font-medium text-slate-600"
          role="status"
        >
          Loading…
        </div>
      ) : null}
      {error ? (
        <div
          className="absolute inset-x-0 top-0 z-20 border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700"
          role="alert"
        >
          {error}
        </div>
      ) : null}
    </div>
  );
}) as <T extends object>(
  props: EveryArrowGridProps<T> & {
    ref?: React.ForwardedRef<EveryArrowGridHandle>;
  }
) => React.ReactElement;

function tabulatorFilterType(operator: EveryArrowGridFilterOperator): string {
  switch (operator) {
    case 'equals':
      return '=';
    case 'notEquals':
      return '!=';
    case 'contains':
      return 'like';
    case 'startsWith':
      return 'starts';
    case 'endsWith':
      return 'ends';
    case 'gt':
      return '>';
    case 'gte':
      return '>=';
    case 'lt':
      return '<';
    case 'lte':
      return '<=';
  }
}

export function everyArrowFilterFromTabulator(
  filter: TabulatorFilter,
  mode: 'local' | 'remote' = 'local'
): EveryArrowGridFilter | undefined {
  // Remote header filters deliberately use a no-op function. Tabulator emits
  // that function as the type; the server contract uses field equality.
  if (typeof filter.type === 'function') {
    return mode === 'remote'
      ? { field: filter.field, operator: 'equals', value: filter.value }
      : undefined;
  }
  const operators: Record<string, EveryArrowGridFilterOperator> = {
    '=': 'equals',
    '!=': 'notEquals',
    like: 'contains',
    starts: 'startsWith',
    ends: 'endsWith',
    '>': 'gt',
    '>=': 'gte',
    '<': 'lt',
    '<=': 'lte',
  };
  const operator = operators[filter.type];
  return operator
    ? { field: filter.field, operator, value: filter.value }
    : undefined;
}
