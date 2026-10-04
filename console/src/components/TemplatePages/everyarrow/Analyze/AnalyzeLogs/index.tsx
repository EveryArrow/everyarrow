import { useEffect, useMemo, useRef, useState } from 'react';
import { AlertCircle, CheckCircle2, RefreshCw, Search } from 'lucide-react';
import useSWR from 'swr';
import { Link, useSearchParams } from 'react-router-dom';
import { sendQuery } from '../../../../../hooks/useBackend';
import { unwrapResponse } from '../../../../../utils/unwrapResponse';
import {
  buildActivityBuckets,
  normalizeServiceActivity,
} from './serviceActivity';

const ACTIVITY_WINDOW_HOURS = 24;
const PAGE_SIZE = 50;

export default function AnalyzeLogs() {
  const [searchParams, setSearchParams] = useSearchParams();
  const initialEndTime = useRef(
    new Date(searchParams.get('end_time') || Date.now())
  );
  const [search, setSearchState] = useState(searchParams.get('q') || '');
  const [application, setApplicationState] = useState(
    searchParams.get('application') || 'all'
  );
  const [status, setStatusState] = useState<'all' | 'successful' | 'failed'>(
    searchParams.get('status') === 'failed' ||
      searchParams.get('status') === 'successful'
      ? (searchParams.get('status') as 'failed' | 'successful')
      : 'all'
  );
  const [hour, setHourState] = useState(searchParams.get('hour') || 'all');
  const endTime = useMemo(
    () => new Date(searchParams.get('end_time') || initialEndTime.current),
    [searchParams]
  );
  const startTime = useMemo(
    () =>
      new Date(
        searchParams.get('start_time') ||
          endTime.getTime() - ACTIVITY_WINDOW_HOURS * 60 * 60 * 1000
      ),
    [endTime, searchParams]
  );
  const environment = searchParams.get('environment');
  const system = searchParams.get('system');
  const job = searchParams.get('job') || 'all';
  const user = searchParams.get('user') || '';
  const orchestrationId = searchParams.get('orchestration_id') || '';
  const groupExecutionId = searchParams.get('group_execution_id') || '';
  const pipelineExecutionId = searchParams.get('pipeline_execution_id') || '';
  const page = Math.max(1, Number(searchParams.get('page')) || 1);

  useEffect(() => {
    setSearchState(searchParams.get('q') || '');
    setApplicationState(searchParams.get('application') || 'all');
    setStatusState(
      searchParams.get('status') === 'failed' ||
        searchParams.get('status') === 'successful'
        ? (searchParams.get('status') as 'failed' | 'successful')
        : 'all'
    );
    setHourState(searchParams.get('hour') || 'all');
  }, [searchParams]);

  const updateUrlFilter = (key: string, value: string) => {
    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current);
        if (!value || value === 'all') next.delete(key);
        else next.set(key, value);
        return next;
      },
      { replace: true }
    );
  };

  const setSearch = (value: string) => {
    setSearchState(value);
    updateUrlFilter('q', value);
  };
  const setApplication = (value: string) => {
    setApplicationState(value);
    updateUrlFilter('application', value);
  };
  const setStatus = (value: 'all' | 'successful' | 'failed') => {
    setStatusState(value);
    updateUrlFilter('status', value);
  };
  const setHour = (value: string) => {
    setHourState(value);
    updateUrlFilter('hour', value);
  };
  const {
    data = [],
    error,
    isLoading,
    isValidating,
    mutate,
  } = useSWR(
    [
      'telemetry-service-activity',
      environment,
      system,
      startTime.toISOString(),
      endTime.toISOString(),
    ],
    async () => {
      const response = unwrapResponse(
        await sendQuery(null, {
          type: 'get_latest_job_executions',
          params: {
            environment,
            system_name: system,
            application_name: null,
            start_time: startTime.toISOString(),
            end_time: endTime.toISOString(),
          },
        })
      );

      if (
        response &&
        typeof response === 'object' &&
        !Array.isArray(response) &&
        'error' in response
      ) {
        throw new Error(String(response.error));
      }

      return normalizeServiceActivity(response);
    },
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      keepPreviousData: true,
    }
  );

  const applications = useMemo(
    () => [...new Set(data.map((log) => log.application))].sort(),
    [data]
  );
  const jobs = useMemo(
    () => [...new Set(data.map((log) => log.job))].sort(),
    [data]
  );
  const buckets = useMemo(() => buildActivityBuckets(data), [data]);
  const maxBucketTotal = Math.max(1, ...buckets.map((bucket) => bucket.total));

  const logs = useMemo(() => {
    const query = search.trim().toLowerCase();
    return data.filter(
      (log) =>
        (!query || JSON.stringify(log).toLowerCase().includes(query)) &&
        (application === 'all' || log.application === application) &&
        (status === 'all' ||
          (status === 'failed' ? log.failed : !log.failed)) &&
        (hour === 'all' || log.startedAt.startsWith(hour)) &&
        (job === 'all' || log.job === job) &&
        (!user || log.user.toLowerCase().includes(user.toLowerCase())) &&
        (!orchestrationId || log.orchestrationId === orchestrationId) &&
        (!groupExecutionId || log.groupExecutionId === groupExecutionId) &&
        (!pipelineExecutionId ||
          log.pipelineExecutionId === pipelineExecutionId)
    );
  }, [
    application,
    data,
    groupExecutionId,
    hour,
    job,
    orchestrationId,
    pipelineExecutionId,
    search,
    status,
    user,
  ]);
  const pageCount = Math.max(1, Math.ceil(logs.length / PAGE_SIZE));
  const visibleLogs = logs.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);

  return (
    <div className="space-y-4 p-4">
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
        <div>
          <h2 className="text-lg font-semibold text-slate-900">
            Service activity logs
          </h2>
          <p className="text-sm text-slate-500">
            Event Manager service activity for this console from the selected
            24-hour window. Runner output remains available on each pipeline
            run.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <label className="relative block">
            <Search className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Search logs"
              className="h-10 w-64 rounded-md border border-slate-300 bg-white pl-9 pr-3 text-sm outline-none focus:border-orange-400 focus:ring-2 focus:ring-orange-100"
            />
          </label>
          <select
            aria-label="Filter by application"
            value={application}
            onChange={(event) => setApplication(event.target.value)}
            className="h-10 max-w-52 rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-700 outline-none focus:border-orange-400 focus:ring-2 focus:ring-orange-100"
          >
            <option value="all">All applications</option>
            {applications.map((name) => (
              <option key={name} value={name}>
                {name}
              </option>
            ))}
          </select>
          <select
            aria-label="Filter by operation"
            value={job}
            onChange={(event) => updateUrlFilter('job', event.target.value)}
            className="h-10 max-w-52 rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-700 outline-none focus:border-orange-400 focus:ring-2 focus:ring-orange-100"
          >
            <option value="all">All operations</option>
            {jobs.map((name) => (
              <option key={name} value={name}>
                {name}
              </option>
            ))}
          </select>
          <select
            aria-label="Filter by status"
            value={status}
            onChange={(event) => setStatus(event.target.value as typeof status)}
            className="h-10 rounded-md border border-slate-300 bg-white px-3 text-sm text-slate-700 outline-none focus:border-orange-400 focus:ring-2 focus:ring-orange-100"
          >
            <option value="all">All statuses</option>
            <option value="successful">Successful</option>
            <option value="failed">Failed</option>
          </select>
          <button
            type="button"
            onClick={() => void mutate()}
            className="inline-flex h-10 items-center gap-2 rounded-md border border-slate-300 px-3 text-sm font-medium text-slate-700 hover:bg-slate-50"
          >
            <RefreshCw
              className={`h-4 w-4 ${isValidating ? 'animate-spin' : ''}`}
            />
            Refresh
          </button>
        </div>
      </div>

      <details
        className="rounded-lg border border-slate-200 bg-white p-4 shadow-sm"
        open={Boolean(
          environment ||
          system ||
          user ||
          orchestrationId ||
          groupExecutionId ||
          pipelineExecutionId
        )}
      >
        <summary className="cursor-pointer text-sm font-semibold text-slate-800">
          Execution and scope filters
        </summary>
        <div className="mt-3 grid gap-3 md:grid-cols-2 xl:grid-cols-3">
          {[
            ['environment', 'Deployment', environment || ''],
            ['system', 'System', system || ''],
            ['user', 'User', user],
            ['orchestration_id', 'Orchestration ID', orchestrationId],
            ['group_execution_id', 'Group execution ID', groupExecutionId],
            [
              'pipeline_execution_id',
              'Pipeline execution ID',
              pipelineExecutionId,
            ],
          ].map(([key, label, value]) => (
            <label key={key} className="text-xs font-medium text-slate-600">
              {label}
              <input
                value={value}
                onChange={(event) => updateUrlFilter(key, event.target.value)}
                className="mt-1 h-9 w-full rounded-md border border-slate-300 bg-white px-3 text-sm font-normal text-slate-800 outline-none focus:border-orange-400 focus:ring-2 focus:ring-orange-100"
              />
            </label>
          ))}
        </div>
        <p className="mt-3 text-xs text-slate-500">
          Scope: your authorized customer activity, {startTime.toLocaleString()}{' '}
          to {endTime.toLocaleString()}.
        </p>
      </details>

      {buckets.length > 0 ? (
        <div className="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
          <div className="mb-3 flex items-center justify-between gap-3">
            <div>
              <h3 className="text-sm font-semibold text-slate-900">
                Activity by hour
              </h3>
              <p className="text-xs text-slate-500">
                Select a bar to filter the log table.
              </p>
            </div>
            {hour !== 'all' ? (
              <button
                type="button"
                onClick={() => setHour('all')}
                className="text-xs font-medium text-orange-600 hover:text-orange-700"
              >
                Clear hour filter
              </button>
            ) : null}
          </div>
          <div className="grid h-32 grid-flow-col auto-cols-fr items-end gap-2">
            {buckets.map((bucket) => (
              <button
                type="button"
                key={bucket.key}
                title={`${bucket.label}: ${bucket.successful} successful, ${bucket.failed} failed`}
                onClick={() =>
                  setHour(hour === bucket.key ? 'all' : bucket.key)
                }
                className={`group flex h-full min-w-0 flex-col items-center justify-end rounded-md px-1 pt-2 transition-colors ${hour === bucket.key ? 'bg-orange-50 ring-2 ring-orange-400' : 'hover:bg-slate-50'}`}
              >
                <span className="mb-1 text-[11px] font-semibold text-slate-600">
                  {bucket.total}
                </span>
                <span
                  className="flex w-full min-w-3 flex-col-reverse overflow-hidden rounded-t bg-slate-100"
                  style={{
                    height: `${Math.max(10, (bucket.total / maxBucketTotal) * 78)}px`,
                  }}
                >
                  <span
                    className="block bg-emerald-500"
                    style={{
                      height: `${(bucket.successful / bucket.total) * 100}%`,
                    }}
                  />
                  <span
                    className="block bg-rose-500"
                    style={{
                      height: `${(bucket.failed / bucket.total) * 100}%`,
                    }}
                  />
                </span>
                <span className="mt-1 truncate text-[10px] text-slate-500">
                  {bucket.key.slice(11)}:00
                </span>
              </button>
            ))}
          </div>
        </div>
      ) : null}

      <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
        <div className="grid grid-cols-[170px_220px_minmax(240px,1fr)_140px] gap-4 border-b border-slate-200 bg-slate-50 px-4 py-3 text-xs font-semibold uppercase tracking-wide text-slate-500">
          <span>Started</span>
          <span>Service</span>
          <span>Details</span>
          <span>Status</span>
        </div>
        {isLoading ? (
          <div className="p-12 text-center text-sm text-slate-500">
            Loading service activity...
          </div>
        ) : error ? (
          <div className="p-12 text-center text-sm text-rose-700">
            Service activity could not be loaded:{' '}
            {error instanceof Error ? error.message : 'Unknown error'}
          </div>
        ) : logs.length === 0 ? (
          <div className="p-12 text-center text-sm text-slate-500">
            No service activity matches the current search and 24-hour window.
          </div>
        ) : (
          <div className="max-h-[calc(100vh-300px)] divide-y divide-slate-100 overflow-auto">
            {visibleLogs.map((log) => (
              <div
                key={log.id}
                className="grid grid-cols-[170px_220px_minmax(240px,1fr)_140px] gap-4 px-4 py-3 text-sm hover:bg-slate-50"
              >
                <span className="text-slate-600">{log.startedAtLabel}</span>
                <div className="min-w-0">
                  <div className="truncate font-medium text-slate-800">
                    {log.job}
                  </div>
                  <div className="truncate text-xs text-slate-500">
                    {log.application} / {log.system}
                  </div>
                  {log.groupExecutionId && log.pipelineExecutionId ? (
                    <Link
                      to={`/pipelines?workspace_tab=runs&orchestration_id=${encodeURIComponent(log.orchestrationId)}&group_execution_id=${encodeURIComponent(log.groupExecutionId)}&execution_id=${encodeURIComponent(log.pipelineExecutionId)}`}
                      className="mt-1 inline-block text-xs font-medium text-orange-600 hover:text-orange-700"
                    >
                      Open pipeline run
                    </Link>
                  ) : null}
                </div>
                {log.details ? (
                  <details className="min-w-0">
                    <summary className="cursor-pointer truncate text-slate-700">
                      {log.failed
                        ? 'Error and execution details'
                        : 'Execution details'}
                    </summary>
                    <pre className="mt-2 max-h-64 overflow-auto whitespace-pre-wrap rounded-md bg-slate-950 p-3 text-xs text-slate-100">
                      {log.details}
                    </pre>
                  </details>
                ) : (
                  <span className="text-slate-400">No details recorded.</span>
                )}
                <span
                  className={`inline-flex h-7 w-fit items-center gap-1.5 rounded-full px-2.5 text-xs font-semibold ${log.failed ? 'bg-rose-100 text-rose-700' : 'bg-emerald-100 text-emerald-700'}`}
                >
                  {log.failed ? (
                    <AlertCircle className="h-3.5 w-3.5" />
                  ) : (
                    <CheckCircle2 className="h-3.5 w-3.5" />
                  )}
                  {log.failed ? 'Failed' : 'Successful'}
                </span>
              </div>
            ))}
          </div>
        )}
        {logs.length > PAGE_SIZE ? (
          <div className="flex items-center justify-between border-t border-slate-200 px-4 py-3 text-sm text-slate-600">
            <span>
              {logs.length} records in the selected scope and time range
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={page <= 1}
                onClick={() => updateUrlFilter('page', String(page - 1))}
                className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40"
              >
                Previous
              </button>
              <span>
                Page {Math.min(page, pageCount)} of {pageCount}
              </span>
              <button
                type="button"
                disabled={page >= pageCount}
                onClick={() => updateUrlFilter('page', String(page + 1))}
                className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40"
              >
                Next
              </button>
            </div>
          </div>
        ) : null}
      </div>
    </div>
  );
}
