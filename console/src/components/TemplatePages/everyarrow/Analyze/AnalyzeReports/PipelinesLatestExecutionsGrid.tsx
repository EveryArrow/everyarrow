import { executionArtifacts } from '../../../../../dittoe/executionArtifacts';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { CustomPopup } from '../../../../CustomPopup';
import {
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  LoaderCircle,
  XCircle,
  X,
} from 'lucide-react';
import {
  type EveryArrowGridColumn,
  type EveryArrowGridFilter,
  type EveryArrowGridSort,
} from '../../../../EveryArrowGrid';
import { EADataWindow } from '../../../../EADataWindow';
import { usePerchStore } from '../../../../../store/perchStore';

interface PipelineStatusIndicatorProps {
  start_at: string;
  end_at?: string | null;
  successful: boolean;
  statistics?: unknown;
  messages?: unknown;
  details?: unknown;
  exception?: string | null;
  execution_id?: string;
  runtime_environment?: string | null;
  detailsUrl?: string;
}

const hasStatistics = (statistics: unknown): boolean => {
  if (statistics == null) return false;
  if (typeof statistics !== 'object') return true;
  return Object.keys(statistics).length > 0;
};

export function formatExecutionTimestamp(value: Date): {
  date: string;
  time: string;
} {
  return {
    date: value.toLocaleDateString([], {
      month: 'numeric',
      day: 'numeric',
      year: '2-digit',
    }),
    time: new Intl.DateTimeFormat([], {
      hour: 'numeric',
      minute: '2-digit',
      second: '2-digit',
    })
      .formatToParts(value)
      .map((part) =>
        part.type === 'second'
          ? `${part.value}.${Math.floor(value.getMilliseconds() / 10)
              .toString()
              .padStart(2, '0')}`
          : part.value
      )
      .join(''),
  };
}

const PipelineStatusIndicator = ({
  start_at,
  end_at,
  successful,
  statistics,
  messages,
  details,
  exception,
  execution_id,
  runtime_environment,
  detailsUrl,
}: PipelineStatusIndicatorProps) => {
  const [popupVisible, setPopupVisible] = useState(false);
  // Grid cells are independent React roots and do not inherit router context.
  const searchParams = new URLSearchParams(typeof window === 'undefined' ? '' : window.location.search);
  const artifacts = executionArtifacts(details, execution_id, searchParams.get('project_id'));
  const [copyMessage, setCopyMessage] = useState('');
  const indicatorRef = useRef<HTMLButtonElement>(null);

  const startAt = new Date(
    /(?:Z|[+-]\d\d:\d\d)$/.test(start_at) ? start_at : `${start_at}Z`
  );
  const timestamp = formatExecutionTimestamp(startAt);
  const statusColor = successful
    ? 'border-emerald-200 bg-emerald-50 text-emerald-700 hover:bg-emerald-100'
    : 'border-rose-200 bg-rose-50 text-rose-700 hover:bg-rose-100';

  return (
    <div className="relative flex items-center justify-center gap-2">
      {/* Status Button */}
      <button
        ref={indicatorRef}
        type="button"
        className={`inline-flex h-8 w-8 items-center justify-center rounded-full border ${statusColor}`}
        aria-expanded={popupVisible}
        aria-label={`Open details for ${successful ? 'successful' : 'failed'} execution${execution_id ? ` ${execution_id}` : ''}`}
        onClick={() => setPopupVisible((visible) => !visible)}
      >
        {successful ? (
          <CheckCircle2 className="h-4 w-4" />
        ) : (
          <XCircle className="h-4 w-4" />
        )}
      </button>

      {/* Popup */}
      <CustomPopup
        visible={popupVisible}
        onClose={() => setPopupVisible(false)}
        targetRef={indicatorRef}
        position="bottom"
        scrollable
      >
        <div className="w-[56rem] max-w-[calc(100vw-56px)]">
          <div className="sticky top-0 z-10 mb-3 flex items-center justify-between gap-3 bg-white pb-2">
            <h3 className="text-base font-semibold text-gray-900">
              Execution details
            </h3>
            <button
              type="button"
              aria-label="Close execution details"
              className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded text-gray-600 hover:bg-gray-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-orange-500"
              onClick={() => {
                setPopupVisible(false);
                indicatorRef.current?.focus();
              }}
            >
              <X className="h-5 w-5" aria-hidden="true" />
            </button>
          </div>
          <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-xs">
            {execution_id && (
              <>
                <dt className="font-semibold text-gray-600">Execution ID</dt>
                <dd className="break-all text-gray-800">{execution_id}</dd>
              </>
            )}
            <dt className="font-semibold text-gray-600">Started</dt>
            <dd className="text-gray-800">{startAt.toLocaleString()}</dd>
            {end_at && (
              <>
                <dt className="font-semibold text-gray-600">Finished</dt>
                <dd className="text-gray-800">
                  {new Date(end_at).toLocaleString()}
                </dd>
              </>
            )}
            {runtime_environment && (
              <>
                <dt className="font-semibold text-gray-600">Runtime</dt>
                <dd className="break-words text-gray-800">
                  {runtime_environment}
                </dd>
              </>
            )}
          </dl>
          {exception && (
            <div className="mt-3">
              <h4 className="font-semibold text-red-600">Exception:</h4>
              <p className="whitespace-pre-wrap [overflow-wrap:anywhere] text-gray-700">{exception}</p>
            </div>
          )}
          {hasStatistics(statistics) && (
            <div className="mt-3">
              <h4 className="font-semibold text-gray-800">Statistics:</h4>
              <pre className="p-2 bg-gray-100 rounded-md text-xs whitespace-pre-wrap [overflow-wrap:anywhere]">
                {JSON.stringify(statistics, null, 2)}
              </pre>
            </div>
          )}
          {hasStatistics(messages) && (
            <div className="mt-3">
              <h4 className="font-semibold text-gray-800">Messages:</h4>
              <pre className="whitespace-pre-wrap [overflow-wrap:anywhere] rounded-md bg-gray-100 p-2 text-xs">
                {JSON.stringify(messages, null, 2)}
              </pre>
            </div>
          )}
          {hasStatistics(details) && (
            <div className="mt-3">
              <div className="flex flex-wrap items-center gap-3">
                <h4 className="font-semibold text-gray-800">Log data:</h4>
                {artifacts?.logsUrl && <a href={artifacts.logsUrl} className="text-orange-600 hover:underline">Open execution logs</a>}
                {artifacts && <button type="button" className="text-orange-600 hover:underline" onClick={async () => {
                  try {
                    await navigator.clipboard.writeText(artifacts.directory);
                    setCopyMessage('Path copied');
                  } catch {
                    setCopyMessage('Unable to copy path. Select it from Log data.');
                  }
                }}>Copy path</button>}
                <span role="status" className="text-xs text-gray-600">{copyMessage}</span>
              </div>
              <pre className="whitespace-pre-wrap [overflow-wrap:anywhere] rounded-md bg-gray-100 p-2 text-xs">
                {JSON.stringify(details, null, 2)}
              </pre>
            </div>
          )}
          {!exception &&
            !hasStatistics(statistics) &&
            !hasStatistics(messages) &&
            !hasStatistics(details) && (
              <p className="mt-3 text-sm text-gray-600">
                This execution did not record additional log data.
              </p>
            )}
          {detailsUrl && (
            <a
              href={detailsUrl}
              className="mt-3 inline-block text-sm font-medium text-orange-600 hover:text-orange-700"
            >
              Open project logs
            </a>
          )}
        </div>
      </CustomPopup>

      {/* Timestamps */}
      <span className="flex flex-col whitespace-nowrap text-center text-xs leading-tight text-slate-500">
        <span>{timestamp.date}</span>
        <span>{timestamp.time}</span>
      </span>
    </div>
  );
};

const prefixes = {
  1: '',
  2: '2nd_',
  3: '3rd_',
};

export interface LatestExecution {
  execution_number: number;
  start_at: string;
  end_at?: string | null;
  successful: boolean;
  statistics?: unknown;
  messages?: unknown;
  details?: unknown;
  exception?: string | null;
  execution_id?: string;
  runtime_environment?: string | null;
  detailsUrl?: string;
  [field: string]: unknown;
}

export interface LatestExecutionSourceRow {
  unit_id: string;
  parent_unit_id?: string | null;
  unit_type: string;
  name: string;
  application: string | null;
  system: string | null;
  has_children?: boolean;
  latest_run_at?: string | null;
  executions: LatestExecution[];
  children?: LatestExecutionSourceRow[];
}

export interface OperationsHierarchyPagination {
  page: number;
  page_size: number;
  total_items: number;
  total_pages: number;
  has_previous: boolean;
  has_next: boolean;
}

export interface OperationsHierarchyResponse {
  data: LatestExecutionSourceRow[];
  parent_unit_id: string | null;
  pagination: OperationsHierarchyPagination;
}

export interface LatestExecutionRow {
  unit_id: string;
  parent_unit_id: string | null;
  type: string;
  operation: string;
  application: string;
  system: string;
  hasChildren: boolean;
  depth: number;
  expanded: boolean;
  loadingChildren: boolean;
  children: LatestExecutionRow[];
  [field: string]: unknown;
}

export function perchUnitTypeLabel(value: unknown): string {
  if (typeof value !== 'string') return 'Unknown';
  switch (
    value
      .trim()
      .toLowerCase()
      .replace(/[\s-]+/g, '_')
  ) {
    case 'g':
    case 'group':
    case 'job_group':
      return 'Job Group';
    case 'j':
    case 'job':
      return 'Job';
    case 't':
    case 'task':
      return 'Task';
    default:
      return value;
  }
}

const executionFields = [
  'last_run',
  '2nd_last_run',
  '3rd_last_run',
  '4th_last_run',
  '5th_last_run',
  '6th_last_run',
  '7th_last_run',
  '8th_last_run',
  '9th_last_run',
  '10th_last_run',
] as const;

export const OPERATIONS_ROOT_PAGE_SIZE = 10;

function createLatestExecutionColumns(
  onToggle?: (row: LatestExecutionRow) => void
): EveryArrowGridColumn<LatestExecutionRow>[] {
  return [
  {
    field: 'operation',
    title: 'Operation',
    width: 320,
    minWidth: 240,
    frozen: true,
    sortable: true,
    filterable: true,
    renderCell: (row) => (
      <div
        className="flex min-w-0 items-center gap-1.5"
        style={{ paddingLeft: `${row.depth * 18}px` }}
      >
        {row.hasChildren ? (
          <button
            type="button"
            className="inline-flex h-5 w-5 shrink-0 items-center justify-center rounded border border-slate-300 bg-white text-slate-700 hover:bg-slate-100"
            aria-label={`${row.expanded ? 'Collapse' : 'Expand'} ${row.operation}`}
            onClick={(event) => {
              event.stopPropagation();
              onToggle?.(row);
            }}
          >
            {row.loadingChildren ? (
              <LoaderCircle className="h-3.5 w-3.5 animate-spin" />
            ) : row.expanded ? (
              <ChevronDown className="h-3.5 w-3.5" />
            ) : (
              <ChevronRight className="h-3.5 w-3.5" />
            )}
          </button>
        ) : (
          <span className="h-5 w-5 shrink-0" aria-hidden="true" />
        )}
        <span
          className="block min-w-0 truncate"
          title={row.operation}
        >
          {row.operation}
        </span>
      </div>
    ),
  },
  {
    field: 'application',
    title: 'Application',
    width: 150,
    minWidth: 130,
    frozen: true,
    sortable: true,
    filterable: true,
    renderCell: (row) => (
      <span className="block truncate" title={row.application}>
        {row.application}
      </span>
    ),
  },
  {
    field: 'system',
    title: 'System',
    width: 140,
    minWidth: 120,
    frozen: true,
    sortable: true,
    filterable: true,
    renderCell: (row) => (
      <span className="block truncate" title={row.system}>
        {row.system}
      </span>
    ),
  },
  {
    field: 'type',
    title: 'Type',
    width: 120,
    minWidth: 110,
    frozen: true,
    sortable: true,
    filterable: true,
    renderCell: (row) => (
      <span className="block truncate" title={row.type}>
        {row.type}
      </span>
    ),
  },
  ...executionFields.map((field) => ({
    field,
    title: field.replace(/_/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase()),
    sortable: field === 'last_run',
    filterable: false,
    align: 'center' as const,
    width: 138,
    minWidth: 132,
    renderCell: (_row: LatestExecutionRow, value: unknown) =>
      value && typeof value === 'object' ? (
        <PipelineStatusIndicator {...(value as LatestExecution)} />
      ) : null,
  })),
  ];
}

const latestExecutionColumns = createLatestExecutionColumns();

export const latestExecutionsGridConfig = {
  columns: latestExecutionColumns,
  pagination: false as const,
  responsive: 'scroll' as const,
};

export function transformLatestExecutions(
  data: readonly LatestExecutionSourceRow[] | null | undefined,
  depth = 0
): LatestExecutionRow[] {
  if (!data) return [];

  return data.map((row) => {
    const type = perchUnitTypeLabel(row.unit_type);
    const transformed: LatestExecutionRow = {
      unit_id: row.unit_id,
      parent_unit_id: row.parent_unit_id ?? null,
      type,
      operation: row.name,
      application: row.application ?? '',
      system: row.system ?? '',
      // Tasks are the terminal Perch unit. This also prevents stale or
      // malformed metadata from advertising a child request that cannot
      // produce another hierarchy level.
      hasChildren:
        type !== 'Task' &&
        (row.has_children ?? Boolean(row.children?.length)),
      depth,
      expanded: false,
      loadingChildren: false,
      children: transformLatestExecutions(row.children, depth + 1),
    };

    for (const execution of row.executions ?? []) {
      const prefix =
        prefixes[execution.execution_number as keyof typeof prefixes] ??
        `${execution.execution_number}th_`;
      transformed[`${prefix}last_run`] = execution;
    }

    return transformed;
  });
}

export function flattenLatestExecutions(
  rows: readonly LatestExecutionRow[],
  expandedIds: ReadonlySet<string>,
  loadingParents: ReadonlySet<string>,
  resolvedLeafIds: ReadonlySet<string>
): LatestExecutionRow[] {
  const flattened: LatestExecutionRow[] = [];
  const append = (items: readonly LatestExecutionRow[], depth: number) => {
    for (const item of items) {
      const hasChildren = item.hasChildren && !resolvedLeafIds.has(item.unit_id);
      const expanded = hasChildren && expandedIds.has(item.unit_id);
      flattened.push({
        ...item,
        depth,
        hasChildren,
        expanded,
        loadingChildren: loadingParents.has(item.unit_id),
      });
      if (expanded && item.children.length > 0) append(item.children, depth + 1);
    }
  };
  append(rows, 0);
  return flattened;
}

const serverFieldByGridField: Readonly<Record<string, string>> = {
  operation: 'name',
  application: 'application_name',
  system: 'system_name',
  type: 'unit_type',
  last_run: 'latest_run_at',
};

const initialOperationsSort: readonly EveryArrowGridSort[] = [
  { field: 'last_run', direction: 'desc' },
];

function serverFilterValue(field: string, value: unknown): unknown {
  if (field !== 'unit_type' || typeof value !== 'string') return value;
  const normalized = value.trim().toLowerCase().replace(/[ -]+/g, '_');
  return normalized === 'job_group' || normalized === 'job' || normalized === 'task'
    ? normalized
    : value;
}

export function operationsHierarchyGridParams(
  sorts: readonly EveryArrowGridSort[],
  filters: readonly EveryArrowGridFilter[],
  search = ''
): Record<string, unknown> {
  const params: Record<string, unknown> = {};
  const normalizedSearch = search.trim();
  if (normalizedSearch) params.search = normalizedSearch;
  const sort = sorts[0];
  if (sort && serverFieldByGridField[sort.field]) {
    params.sort_field = serverFieldByGridField[sort.field];
    params.sort_direction = sort.direction;
  }
  for (const filter of filters) {
    const field = serverFieldByGridField[filter.field];
    if (!field || filter.value == null || String(filter.value).trim() === '') continue;
    params[field] = serverFilterValue(field, filter.value);
  }
  return params;
}

export function operationsHierarchyChildGridParams(
  gridParams: Readonly<Record<string, unknown>>
): Record<string, unknown> {
  const params: Record<string, unknown> = {};
  if (gridParams.sort_field !== undefined) {
    params.sort_field = gridParams.sort_field;
  }
  if (gridParams.sort_direction !== undefined) {
    params.sort_direction = gridParams.sort_direction;
  }
  return params;
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === 'object' && !Array.isArray(value);

function hierarchyEnvelope(value: unknown): Record<string, unknown> | null {
  if (typeof value === 'string') {
    try {
      return hierarchyEnvelope(JSON.parse(value));
    } catch {
      return null;
    }
  }
  if (!isRecord(value)) return null;
  if (Array.isArray(value.data) && isRecord(value.pagination)) return value;
  return hierarchyEnvelope(value.body) ?? hierarchyEnvelope(value.data);
}

export function parseOperationsHierarchyResponse(
  response: unknown
): OperationsHierarchyResponse {
  const value = hierarchyEnvelope(response);
  if (!value) throw new Error('Perch returned an invalid hierarchy response.');
  if (typeof value.error === 'string') throw new Error(value.error);
  if (!Array.isArray(value.data) || !isRecord(value.pagination)) {
    throw new Error('Perch returned an invalid hierarchy response.');
  }

  const rows = value.data.map((candidate) => {
    if (
      !isRecord(candidate) ||
      typeof candidate.unit_id !== 'string' ||
      typeof candidate.unit_type !== 'string' ||
      typeof candidate.name !== 'string' ||
      typeof candidate.has_children !== 'boolean' ||
      !Array.isArray(candidate.executions)
    ) {
      throw new Error('Perch returned an invalid hierarchy node.');
    }
    return candidate as unknown as LatestExecutionSourceRow;
  });

  const pagination = value.pagination;
  const numberField = (name: string): number => {
    const field = pagination[name];
    if (typeof field !== 'number' || !Number.isFinite(field)) {
      throw new Error('Perch returned invalid hierarchy pagination.');
    }
    return field;
  };

  return {
    data: rows,
    parent_unit_id:
      typeof value.parent_unit_id === 'string' ? value.parent_unit_id : null,
    pagination: {
      page: numberField('page'),
      page_size: numberField('page_size'),
      total_items: numberField('total_items'),
      total_pages: numberField('total_pages'),
      has_previous: pagination.has_previous === true,
      has_next: pagination.has_next === true,
    },
  };
}

function attachCachedChildren(
  rows: readonly LatestExecutionSourceRow[],
  childrenByParent: Readonly<Record<string, LatestExecutionSourceRow[]>>
): LatestExecutionSourceRow[] {
  return rows.map((row) => {
    const cached = childrenByParent[row.unit_id];
    return cached
      ? { ...row, children: attachCachedChildren(cached, childrenByParent) }
      : row;
  });
}

function hasFailedExecution(row: LatestExecutionRow): boolean {
  return executionFields.some((field) => {
    const execution = row[field];
    return (
      execution !== null &&
      typeof execution === 'object' &&
      (execution as LatestExecution).successful === false
    );
  });
}

export function pruneLatestExecutionsToFailures(
  rows: readonly LatestExecutionRow[]
): LatestExecutionRow[] {
  return rows.flatMap((row) => {
    const children = pruneLatestExecutionsToFailures(row.children);
    return hasFailedExecution(row) || children.length > 0
      ? [{ ...row, children }]
      : [];
  });
}

interface PipelinesLatestExecutionsGridProps {
  data?: readonly LatestExecutionSourceRow[] | null;
  queryParams?: Record<string, unknown>;
  loadHierarchy?: (params: Record<string, unknown>) => Promise<unknown>;
}

const PipelinesLatestExecutionsGrid = ({
  data,
  queryParams,
  loadHierarchy,
}: PipelinesLatestExecutionsGridProps) => {
  const failuresOnly = usePerchStore((state) => state.failuresOnly);
  const [page, setPage] = useState(1);
  const [rootResponse, setRootResponse] =
    useState<OperationsHierarchyResponse | null>(null);
  const [childrenByParent, setChildrenByParent] = useState<
    Record<string, LatestExecutionSourceRow[]>
  >({});
  const [expandedIds, setExpandedIds] = useState<Set<string>>(new Set());
  const [resolvedLeafIds, setResolvedLeafIds] = useState<Set<string>>(
    new Set()
  );
  const [loadingParents, setLoadingParents] = useState<Set<string>>(new Set());
  const [sorts, setSorts] = useState<EveryArrowGridSort[]>([
    ...initialOperationsSort,
  ]);
  const [filters, setFilters] = useState<EveryArrowGridFilter[]>([]);
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const requestGeneration = useRef(0);
  const usesRemoteHierarchy =
    queryParams !== undefined && loadHierarchy !== undefined;
  const queryKey = JSON.stringify(queryParams ?? null);
  const stableQueryParams = useMemo(() => queryParams ?? {}, [queryKey]);
  const gridQueryParams = useMemo(
    () => operationsHierarchyGridParams(sorts, filters, search),
    [filters, search, sorts]
  );
  const gridQueryKey = JSON.stringify(gridQueryParams);
  const childGridQueryParams = useMemo(
    () => operationsHierarchyChildGridParams(gridQueryParams),
    [gridQueryParams]
  );

  useEffect(() => {
    setPage(1);
    setChildrenByParent({});
    setExpandedIds(new Set());
    setResolvedLeafIds(new Set());
  }, [queryKey, gridQueryKey, failuresOnly]);

  useEffect(() => {
    if (!usesRemoteHierarchy) {
      setLoading(false);
      setError(null);
      return;
    }
    const generation = ++requestGeneration.current;
    setLoading(true);
    setError(null);
    void loadHierarchy!({
      ...stableQueryParams,
      ...gridQueryParams,
      failures_only: failuresOnly,
      page,
      page_size: OPERATIONS_ROOT_PAGE_SIZE,
      latest_executions_limit: 10,
    })
      .then(parseOperationsHierarchyResponse)
      .then((response) => {
        if (requestGeneration.current === generation) setRootResponse(response);
      })
      .catch((cause: unknown) => {
        if (requestGeneration.current === generation) {
          setError(
            cause instanceof Error
              ? cause.message
              : 'Unable to load Perch Operations.'
          );
        }
      })
      .finally(() => {
        if (requestGeneration.current === generation) setLoading(false);
      });
  }, [
    failuresOnly,
    gridQueryKey,
    gridQueryParams,
    loadHierarchy,
    page,
    queryKey,
    stableQueryParams,
    usesRemoteHierarchy,
  ]);

  const loadChildren = useCallback(
    async (row: LatestExecutionRow): Promise<boolean> => {
      if (
        !usesRemoteHierarchy ||
        !row.hasChildren ||
        childrenByParent[row.unit_id]
      )
        return Boolean(childrenByParent[row.unit_id]?.length);
      const generation = requestGeneration.current;
      setLoadingParents((current) => new Set(current).add(row.unit_id));
      try {
        const children: LatestExecutionSourceRow[] = [];
        let childPage = 1;
        let hasNext = false;
        do {
          const response = parseOperationsHierarchyResponse(
            await loadHierarchy!({
              ...stableQueryParams,
              ...childGridQueryParams,
              parent_unit_id: row.unit_id,
              failures_only: failuresOnly,
              page: childPage,
              page_size: 200,
              latest_executions_limit: 10,
            })
          );
          children.push(...response.data);
          hasNext = response.pagination.has_next;
          childPage += 1;
        } while (hasNext);
        if (requestGeneration.current === generation) {
          setChildrenByParent((current) => ({
            ...current,
            [row.unit_id]: children,
          }));
          if (children.length === 0) {
            setResolvedLeafIds((current) =>
              new Set(current).add(row.unit_id)
            );
          }
        }
        return children.length > 0;
      } catch (cause) {
        setError(
          cause instanceof Error
            ? cause.message
            : 'Unable to load Perch children.'
        );
        return false;
      } finally {
        setLoadingParents((current) => {
          const next = new Set(current);
          next.delete(row.unit_id);
          return next;
        });
      }
    },
    [
      childrenByParent,
      failuresOnly,
      childGridQueryParams,
      loadHierarchy,
      stableQueryParams,
      usesRemoteHierarchy,
    ]
  );

  const toggleRow = useCallback(
    async (row: LatestExecutionRow) => {
      if (!row.hasChildren || loadingParents.has(row.unit_id)) return;
      if (expandedIds.has(row.unit_id)) {
        setExpandedIds((current) => {
          const next = new Set(current);
          next.delete(row.unit_id);
          return next;
        });
        return;
      }

      const cached = childrenByParent[row.unit_id];
      const hasChildren = cached ? cached.length > 0 : await loadChildren(row);
      if (hasChildren) {
        setExpandedIds((current) => new Set(current).add(row.unit_id));
      }
    },
    [childrenByParent, expandedIds, loadChildren, loadingParents]
  );

  // Keep the Tabulator column contract stable. Recreating columns destroys and
  // rebuilds the table, which loses its rendered rows and scroll state while a
  // hierarchy request is resolving.
  const toggleRowRef = useRef(toggleRow);
  toggleRowRef.current = toggleRow;
  const handleToggleRow = useCallback((row: LatestExecutionRow) => {
    void toggleRowRef.current(row);
  }, []);

  const rows = useMemo(
    () =>
      transformLatestExecutions(
        attachCachedChildren(rootResponse?.data ?? data ?? [], childrenByParent)
      ),
    [childrenByParent, data, rootResponse?.data]
  );
  const treeRows = useMemo(
    () =>
      usesRemoteHierarchy || !failuresOnly
        ? rows
        : pruneLatestExecutionsToFailures(rows),
    [failuresOnly, rows, usesRemoteHierarchy]
  );
  const visibleRows = useMemo(
    () =>
      flattenLatestExecutions(
        treeRows,
        expandedIds,
        loadingParents,
        resolvedLeafIds
      ),
    [expandedIds, loadingParents, resolvedLeafIds, treeRows]
  );
  const columns = useMemo(
    () => createLatestExecutionColumns(handleToggleRow),
    [handleToggleRow]
  );
  const pagination = rootResponse?.pagination;

  const updateSorts = useCallback((next: EveryArrowGridSort[]) => {
    setSorts((current) =>
      JSON.stringify(current) === JSON.stringify(next) ? current : next
    );
  }, []);

  const updateFilters = useCallback((next: EveryArrowGridFilter[]) => {
    setFilters((current) =>
      JSON.stringify(current) === JSON.stringify(next) ? current : next
    );
  }, []);

  const updateSearch = useCallback((next: string) => {
    setSearch((current) => (current === next ? current : next));
  }, []);

  return (
    <div className="w-full min-w-0 max-w-full overflow-hidden rounded-md bg-white p-3 shadow-md">
      <EADataWindow
        ariaLabel="Latest pipeline executions"
        data={visibleRows}
        columns={columns}
        getRowId={(row) => row.unit_id}
        loading={loading}
        error={error}
        pagination={latestExecutionsGridConfig.pagination}
        responsive={latestExecutionsGridConfig.responsive}
        initialSort={initialOperationsSort}
        sortMode={usesRemoteHierarchy ? 'remote' : 'local'}
        filterMode={usesRemoteHierarchy ? 'remote' : 'local'}
        onSortChange={usesRemoteHierarchy ? updateSorts : undefined}
        onFilterChange={usesRemoteHierarchy ? updateFilters : undefined}
        searchable
        searchMode={usesRemoteHierarchy ? 'remote' : 'local'}
        onSearchChange={usesRemoteHierarchy ? updateSearch : undefined}
        showHeaderFilters
        minimumHeight={360}
        bottomGutter={24}
      />
      {pagination && pagination.total_pages > 1 && (
        <div className="mt-3 flex items-center justify-end gap-2 text-sm text-slate-600">
          <button
            type="button"
            className="rounded border px-3 py-1 disabled:opacity-50"
            disabled={!pagination.has_previous || loading}
            onClick={() => setPage((current) => Math.max(1, current - 1))}
          >
            Previous
          </button>
          <span>
            Page {pagination.page} of {pagination.total_pages}
          </span>
          <button
            type="button"
            className="rounded border px-3 py-1 disabled:opacity-50"
            disabled={!pagination.has_next || loading}
            onClick={() => setPage((current) => current + 1)}
          >
            Next
          </button>
        </div>
      )}
      {loadingParents.size > 0 && (
        <p className="mt-2 text-xs text-slate-500">Loading child operations…</p>
      )}
    </div>
  );
};

export default PipelinesLatestExecutionsGrid;
