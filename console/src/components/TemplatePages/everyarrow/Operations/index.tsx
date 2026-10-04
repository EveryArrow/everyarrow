import { useCallback, useEffect, useMemo, useState } from 'react';
import { AlertTriangle, CheckCircle2, Loader2, Play } from 'lucide-react';
import { useCustomEventListener } from 'react-custom-events';
import { useParams } from 'react-router-dom';
import { toast } from 'sonner';
import type { IconType } from 'react-icons';
import type { ConsoleZoneObjectModel } from '../../../../models/ConsoleZoneObjectModel';
import { sendEvent } from '../../../../hooks/useBackend';
import { getIcon } from '../../../../utils';

interface OperationsTool {
  id: string;
  label: string;
  description?: string;
  category: string;
  surface?: string;
  enabled: boolean;
  executable: boolean;
  serviceType?: string | null;
  icon?: string;
  risk?: string;
  requiredRoleTemplate?: string;
  defaultParams?: Record<string, unknown>;
}

interface OperationsToolCatalog {
  version?: number;
  surface?: string;
  tools: OperationsTool[];
}

interface BugStomperSummary {
  totalServices?: number;
  uiObservedServices?: number;
  registryServices?: number;
  genericDbServices?: number;
  customJavaServices?: number;
  pluginHandlerServices?: number;
  runnerMessageServices?: number;
  streamingContracts?: number;
  externalValidationSteps?: number;
  scenarios?: number;
  featureTests?: number;
  unresolvedServices?: number;
  blockedRunnableServices?: number;
}

interface BugStomperOutputs {
  crawlerResultJsonPath?: string;
  crawlerReportMarkdownPath?: string;
  crawlerPlaybackMetadataPath?: string;
}

interface BugStomperFailure {
  source?: string;
  stage?: string;
  title?: string;
  message?: string;
}

interface BugStomperResult {
  success?: boolean;
  mode?: string;
  profileId?: string;
  applicationId?: string;
  featureId?: string;
  promotionTarget?: string;
  runRoot?: string;
  completedAt?: string;
  contractSummary?: BugStomperSummary;
  outputs?: BugStomperOutputs;
  failedMessages?: BugStomperFailure[];
}

interface ToolRunState {
  tool: OperationsTool;
  result: BugStomperResult;
}

const TOOL_LIST_SERVICE_TYPE = 'ea_operations.tools.list';
const TOOL_RUN_SERVICE_TYPE = 'ea_operations.tools.run';
const TOOLBAR_SIGNAL = 'onOperationsToolRun';

const CATEGORY_BY_ROUTE: Record<string, string> = {
  bugstomper: 'BugStomper',
  'surface-checks': 'Surface Checks',
  'registry-checks': 'Registry Checks',
  'architecture-checks': 'Architecture Checks',
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null;

const unwrapPayload = (response: unknown): unknown => {
  if (!isRecord(response)) {
    return response;
  }

  const body = response.body;
  if (isRecord(body)) {
    return isRecord(body.data) ? body.data : body;
  }

  return response;
};

const toCatalog = (response: unknown): OperationsToolCatalog => {
  const payload = unwrapPayload(response);
  if (isRecord(payload) && Array.isArray(payload.tools)) {
    return payload as unknown as OperationsToolCatalog;
  }
  return { tools: [] };
};

const toRunState = (
  response: unknown,
  fallbackTool: OperationsTool
): ToolRunState => {
  const payload = unwrapPayload(response);
  if (isRecord(payload)) {
    const tool = isRecord(payload.tool)
      ? (payload.tool as unknown as OperationsTool)
      : fallbackTool;
    const result = unwrapPayload(payload.result) as BugStomperResult;
    return { tool, result: isRecord(result) ? result : {} };
  }
  return { tool: fallbackTool, result: {} };
};

const summaryRows = (
  summary?: BugStomperSummary
): Array<[string, number | undefined]> => [
  ['Total services', summary?.totalServices],
  ['UI observed', summary?.uiObservedServices],
  ['Registry services', summary?.registryServices],
  ['Generic DB services', summary?.genericDbServices],
  ['Custom Java services', summary?.customJavaServices],
  ['Plugin handlers', summary?.pluginHandlerServices],
  ['Streaming contracts', summary?.streamingContracts],
  ['Scenarios', summary?.scenarios],
  ['Unresolved services', summary?.unresolvedServices],
  ['Blocked runnable', summary?.blockedRunnableServices],
];

const groupedTools = (tools: OperationsTool[]) =>
  tools.reduce<Record<string, OperationsTool[]>>((groups, tool) => {
    const key = tool.category || 'Operations';
    groups[key] = [...(groups[key] || []), tool];
    return groups;
  }, {});

const toolIcon = (tool: OperationsTool): IconType =>
  getIcon(tool.icon || 'MdInfo');

export default function Operations() {
  const { secondNav } = useParams();
  const [catalog, setCatalog] = useState<OperationsToolCatalog>({ tools: [] });
  const [catalogLoading, setCatalogLoading] = useState(true);
  const [catalogError, setCatalogError] = useState<string | null>(null);
  const [latestRun, setLatestRun] = useState<ToolRunState | null>(null);
  const [runningToolId, setRunningToolId] = useState<string | null>(null);

  const toolsForRoute = useMemo(() => {
    const category = secondNav ? CATEGORY_BY_ROUTE[secondNav] : null;
    return category
      ? catalog.tools.filter((tool) => tool.category === category)
      : catalog.tools;
  }, [catalog.tools, secondNav]);

  const toolsById = useMemo(
    () => new Map(catalog.tools.map((tool) => [tool.id, tool])),
    [catalog.tools]
  );

  const toolGroups = useMemo(() => groupedTools(toolsForRoute), [toolsForRoute]);
  const latestResult = latestRun?.result ?? null;
  const failures = latestResult?.failedMessages ?? [];
  const hasFailures = failures.length > 0 || latestResult?.success === false;
  const StatusIcon = hasFailures ? AlertTriangle : CheckCircle2;
  const rows = useMemo(
    () => summaryRows(latestResult?.contractSummary),
    [latestResult?.contractSummary]
  );

  const loadCatalog = useCallback(async () => {
    setCatalogLoading(true);
    setCatalogError(null);
    try {
      const response = await sendEvent(
        null,
        {
          type: TOOL_LIST_SERVICE_TYPE,
          params: {},
        },
        600000
      );
      setCatalog(toCatalog(response));
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      setCatalogError(message);
      toast.error(message);
    } finally {
      setCatalogLoading(false);
    }
  }, []);

  useEffect(() => {
    loadCatalog();
  }, [loadCatalog]);

  const runTool = useCallback(
    async (toolId: string) => {
      const tool = toolsById.get(toolId);
      if (!tool) {
        toast.error(`Unknown operations tool: ${toolId}`);
        return;
      }
      if (!tool.enabled || !tool.executable) {
        toast.info(`${tool.label} is catalog-only right now`);
        return;
      }

      setRunningToolId(tool.id);
      try {
        const response = await sendEvent(
          null,
          {
            type: TOOL_RUN_SERVICE_TYPE,
            params: {
              toolId: tool.id,
            },
          },
          900000
        );
        const runState = toRunState(response, tool);
        setLatestRun(runState);
        if (runState.result.success === false) {
          toast.error(`${tool.label} completed with failures`);
        } else {
          toast.success(`${tool.label} completed`);
        }
      } catch (error) {
        const message = error instanceof Error ? error.message : String(error);
        toast.error(message);
      } finally {
        setRunningToolId(null);
      }
    },
    [toolsById]
  );

  useCustomEventListener(
    TOOLBAR_SIGNAL,
    (event: unknown) => {
      const item = isRecord(event)
        ? (event.item as ConsoleZoneObjectModel | undefined)
        : undefined;
      const toolId = item?.embedded_path;
      if (toolId) {
        runTool(toolId);
      }
    },
    [runTool]
  );

  return (
    <div className="min-h-full bg-slate-50 p-6 text-slate-900">
      <div className="mx-auto flex max-w-6xl flex-col gap-5">
        <header className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 pb-4">
          <div>
            <h1 className="text-2xl font-semibold">Operations</h1>
            <p className="text-sm text-slate-600">
              {catalog.surface || 'everyarrow-internal'}
            </p>
          </div>
          <button
            type="button"
            onClick={loadCatalog}
            disabled={catalogLoading || runningToolId !== null}
            className="inline-flex h-10 items-center gap-2 rounded-md border border-slate-300 bg-white px-3 text-sm font-medium text-slate-800 shadow-sm transition hover:bg-slate-100 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {catalogLoading && <Loader2 className="h-4 w-4 animate-spin" />}
            Refresh
          </button>
        </header>

        {catalogError && (
          <div className="rounded-md border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900">
            {catalogError}
          </div>
        )}

        <section className="grid gap-4 lg:grid-cols-2">
          {Object.entries(toolGroups).map(([category, tools]) => (
            <div
              key={category}
              className="rounded-md border border-slate-200 bg-white p-4 shadow-sm"
            >
              <h2 className="mb-3 text-lg font-semibold">{category}</h2>
              <div className="flex flex-col gap-3">
                {tools.map((tool) => {
                  const Icon = toolIcon(tool);
                  const isRunning = runningToolId === tool.id;
                  const canRun = tool.enabled && tool.executable;

                  return (
                    <div
                      key={tool.id}
                      className="flex items-start justify-between gap-3 rounded-md border border-slate-200 p-3"
                    >
                      <div className="flex min-w-0 gap-3">
                        <Icon className="mt-1 h-5 w-5 shrink-0 text-slate-700" />
                        <div className="min-w-0">
                          <h3 className="font-semibold">{tool.label}</h3>
                          <p className="mt-1 text-sm text-slate-600">
                            {tool.description}
                          </p>
                          <p className="mt-2 text-xs uppercase tracking-wide text-slate-500">
                            {tool.risk || 'read_only'}
                          </p>
                        </div>
                      </div>
                      <button
                        type="button"
                        disabled={!canRun || runningToolId !== null}
                        onClick={() => runTool(tool.id)}
                        className="inline-flex h-9 shrink-0 items-center gap-2 rounded-md border border-slate-300 bg-white px-3 text-sm font-medium text-slate-800 shadow-sm transition hover:bg-slate-100 disabled:cursor-not-allowed disabled:opacity-60"
                      >
                        {isRunning ? (
                          <Loader2 className="h-4 w-4 animate-spin" />
                        ) : (
                          <Play className="h-4 w-4" />
                        )}
                        {canRun ? (isRunning ? 'Running' : 'Run') : 'Catalog'}
                      </button>
                    </div>
                  );
                })}
              </div>
            </div>
          ))}
        </section>

        {latestRun && latestResult && (
          <section className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_360px]">
            <div className="rounded-md border border-slate-200 bg-white p-4 shadow-sm">
              <div className="mb-4 flex items-center gap-2">
                <StatusIcon
                  className={`h-5 w-5 ${
                    hasFailures ? 'text-amber-600' : 'text-emerald-600'
                  }`}
                />
                <div>
                  <h2 className="text-lg font-semibold">
                    {latestRun.tool.label}: {latestResult.success === false ? 'Failed' : 'Passed'}
                  </h2>
                  <p className="text-sm text-slate-600">
                    {latestResult.mode} / {latestResult.promotionTarget}
                  </p>
                </div>
              </div>

              <dl className="grid gap-3 sm:grid-cols-2">
                <div>
                  <dt className="text-xs font-semibold uppercase text-slate-500">
                    Application
                  </dt>
                  <dd className="text-sm">{latestResult.applicationId}</dd>
                </div>
                <div>
                  <dt className="text-xs font-semibold uppercase text-slate-500">
                    Feature
                  </dt>
                  <dd className="text-sm">{latestResult.featureId}</dd>
                </div>
                <div className="sm:col-span-2">
                  <dt className="text-xs font-semibold uppercase text-slate-500">
                    Run folder
                  </dt>
                  <dd className="break-all text-sm">{latestResult.runRoot}</dd>
                </div>
                <div className="sm:col-span-2">
                  <dt className="text-xs font-semibold uppercase text-slate-500">
                    Report
                  </dt>
                  <dd className="break-all text-sm">
                    {latestResult.outputs?.crawlerReportMarkdownPath}
                  </dd>
                </div>
              </dl>

              {failures.length > 0 && (
                <div className="mt-5 border-t border-slate-200 pt-4">
                  <h3 className="mb-2 text-sm font-semibold">Failed Messages</h3>
                  <div className="space-y-2">
                    {failures.map((failure, index) => (
                      <div
                        key={`${failure.stage || 'stage'}-${index}`}
                        className="rounded-md border border-amber-200 bg-amber-50 p-3 text-sm"
                      >
                        <div className="font-medium">
                          {failure.title || failure.stage}
                        </div>
                        <div className="mt-1 text-amber-900">
                          {failure.message}
                        </div>
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>

            <aside className="rounded-md border border-slate-200 bg-white p-4 shadow-sm">
              <h2 className="mb-3 text-lg font-semibold">Contract Summary</h2>
              <div className="divide-y divide-slate-100">
                {rows.map(([label, value]) => (
                  <div
                    key={label}
                    className="flex items-center justify-between py-2 text-sm"
                  >
                    <span className="text-slate-600">{label}</span>
                    <span className="font-semibold">{value ?? '-'}</span>
                  </div>
                ))}
              </div>
            </aside>
          </section>
        )}
      </div>
    </div>
  );
}
