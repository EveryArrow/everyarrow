import { useState } from 'react';
import { ArrowLeft, Check, Copy, Loader2, Lock } from 'lucide-react';
import { useFoundryProjectEndpoint } from '../../../../hooks/useFoundryConsole';
import { buildFoundryProjectRoutePrefix } from './foundryRoutes';

export default function EndpointDetail({
  projectId,
  endpointId,
  onBack,
}: {
  projectId: string;
  endpointId: string;
  onBack: () => void;
}) {
  const {
    data: endpoint,
    error,
    isLoading,
  } = useFoundryProjectEndpoint(projectId, endpointId);
  const [copied, setCopied] = useState(false);
  const [definitionTab, setDefinitionTab] = useState<'schema' | 'function'>(
    'schema'
  );

  if (isLoading) {
    return (
      <div className="flex h-full items-center justify-center">
        <Loader2 className="h-8 w-8 animate-spin text-muted-foreground" />
      </div>
    );
  }

  if (error || !endpoint) {
    return (
      <div className="p-8">
        <button
          onClick={onBack}
          className="mb-5 flex items-center gap-2 text-sm text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft className="h-4 w-4" /> Back to project
        </button>
        <h1 className="text-xl font-semibold">Endpoint could not be loaded</h1>
        <p className="mt-2 text-sm text-muted-foreground">
          {error?.message || 'Endpoint not found.'}
        </p>
      </div>
    );
  }

  const hasRequestSchema = Boolean(endpoint.request_schema);
  const activeDefinitionTab =
    definitionTab === 'schema' && !hasRequestSchema
      ? 'function'
      : definitionTab;
  const requestSchemaJson = hasRequestSchema
    ? JSON.stringify(endpoint.request_schema, null, 2)
    : '';

  const copyDefinition = async () => {
    const content =
      activeDefinitionTab === 'schema'
        ? requestSchemaJson
        : endpoint.function.definition;
    await navigator.clipboard.writeText(content);
    setCopied(true);
    setTimeout(() => setCopied(false), 1500);
  };

  const routePrefix = buildFoundryProjectRoutePrefix(
    projectId,
    endpoint.project_name
  );
  const routeSuffix = endpoint.route_path.startsWith(routePrefix)
    ? endpoint.route_path.slice(routePrefix.length) || '/'
    : endpoint.route_path;

  return (
    <div className="h-full overflow-y-auto bg-slate-50">
      <header className="border-b border-border bg-white px-8 py-6">
        <button
          onClick={onBack}
          className="mb-4 flex items-center gap-2 text-sm text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft className="h-4 w-4" /> Back to {endpoint.project_name}
        </button>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex items-center gap-3">
              <span className="rounded-md bg-blue-100 px-2.5 py-1 text-xs font-bold text-blue-700">
                {endpoint.http_method}
              </span>
              <h1 className="text-2xl font-semibold">{endpoint.db_function}</h1>
            </div>
            <p className="mt-2 font-mono text-sm text-muted-foreground">
              {endpoint.schema_name}.{endpoint.db_function}
            </p>
          </div>
          <div className="flex items-center gap-2 rounded-full border border-emerald-200 bg-emerald-50 px-3 py-1.5 text-xs font-medium text-emerald-800">
            <Lock className="h-3.5 w-3.5" /> Platform authentication required
          </div>
        </div>
      </header>

      <main className="grid gap-6 p-8 xl:grid-cols-[minmax(0,1fr)_380px]">
        <section className="min-w-0 rounded-xl border border-border bg-white shadow-sm">
          <div className="flex flex-wrap items-center justify-between gap-4 border-b border-border px-5 pt-4">
            <div>
              <h2 className="font-semibold">Generated contract</h2>
              <p className="mt-1 text-xs text-muted-foreground">
                Inspect the request payload schema and its generated database
                function.
              </p>
            </div>
            <button
              onClick={copyDefinition}
              className="flex items-center gap-2 rounded-md border border-border px-3 py-1.5 text-sm hover:bg-accent"
            >
              {copied ? (
                <Check className="h-4 w-4" />
              ) : (
                <Copy className="h-4 w-4" />
              )}
              {copied
                ? 'Copied'
                : activeDefinitionTab === 'schema'
                  ? 'Copy schema'
                  : 'Copy SQL'}
            </button>
            <div
              className="flex w-full gap-1"
              role="tablist"
              aria-label="Generated endpoint contract"
            >
              <button
                type="button"
                role="tab"
                aria-selected={activeDefinitionTab === 'schema'}
                disabled={!hasRequestSchema}
                onClick={() => setDefinitionTab('schema')}
                className={`border-b-2 px-3 py-3 text-sm font-medium ${
                  activeDefinitionTab === 'schema'
                    ? 'border-orange-500 text-slate-950'
                    : 'border-transparent text-muted-foreground hover:text-foreground'
                } disabled:cursor-not-allowed disabled:opacity-45`}
              >
                Schema
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={activeDefinitionTab === 'function'}
                onClick={() => setDefinitionTab('function')}
                className={`border-b-2 px-3 py-3 text-sm font-medium ${
                  activeDefinitionTab === 'function'
                    ? 'border-orange-500 text-slate-950'
                    : 'border-transparent text-muted-foreground hover:text-foreground'
                }`}
              >
                Database Function
              </button>
            </div>
          </div>
          <div
            role="tabpanel"
            aria-label="Request schema"
            hidden={activeDefinitionTab !== 'schema'}
          >
            <div className="border-b border-border px-5 py-3 text-xs text-muted-foreground">
              Generated from the stored procedure&apos;s input contract and database
              column types.
            </div>
            <pre className="max-h-[65vh] overflow-auto bg-slate-950 p-5 text-sm leading-6 text-slate-100">
              <code>{requestSchemaJson}</code>
            </pre>
          </div>
          <div
            role="tabpanel"
            aria-label="Database function"
            hidden={activeDefinitionTab !== 'function'}
          >
            <div className="border-b border-border px-5 py-3 text-xs text-muted-foreground">
              Fetched live from the project database. It is never stored in the
              Foundry registry.
            </div>
            <div className="grid gap-px border-b border-border bg-border sm:grid-cols-2">
              <div className="bg-white px-5 py-3">
                <span className="text-xs uppercase tracking-wide text-muted-foreground">
                  Arguments
                </span>
                <p className="mt-1 font-mono text-sm">
                  {endpoint.function.arguments || 'none'}
                </p>
              </div>
              <div className="bg-white px-5 py-3">
                <span className="text-xs uppercase tracking-wide text-muted-foreground">
                  Returns
                </span>
                <p className="mt-1 font-mono text-sm">
                  {endpoint.function.result}
                </p>
              </div>
            </div>
            <pre className="max-h-[65vh] overflow-auto bg-slate-950 p-5 text-sm leading-6 text-slate-100">
              <code>{endpoint.function.definition}</code>
            </pre>
          </div>
        </section>

        <aside className="h-fit rounded-xl border border-border bg-white p-5 shadow-sm">
          <div className="flex items-center justify-between gap-3">
            <h2 className="text-lg font-semibold text-slate-950">
              Endpoint behavior
            </h2>
            <span className="rounded-full bg-slate-100 px-2.5 py-1 text-xs font-semibold text-slate-600">
              Read only
            </span>
          </div>
          <p className="mt-1 text-sm text-muted-foreground">
            Generated from the live registry. Editing is temporarily disabled.
          </p>

          <label className="mt-6 block text-sm font-medium text-slate-900">
            HTTP method
          </label>
          <select
            value={endpoint.http_method}
            disabled
            aria-label="HTTP method (read only)"
            className="mt-2 w-full cursor-not-allowed rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-800 opacity-100"
          >
            <option>{endpoint.http_method}</option>
          </select>

          <label className="mt-5 block text-sm font-medium text-slate-900">
            Project route
          </label>
          <div className="mt-2 flex overflow-hidden rounded-md border border-slate-200 bg-slate-50">
            <span className="max-w-[48%] truncate border-r border-slate-200 bg-slate-100 px-3 py-2 font-mono text-xs text-slate-600">
              {routePrefix}
            </span>
            <input
              value={
                routeSuffix.startsWith('/') ? routeSuffix : `/${routeSuffix}`
              }
              readOnly
              aria-label="Project route (read only)"
              className="min-w-0 flex-1 cursor-default bg-white px-3 py-2 font-mono text-xs text-slate-900 outline-none selection:bg-orange-100 selection:text-slate-900"
            />
          </div>
          <p className="mt-1.5 text-xs text-slate-500">
            Routes remain isolated to this project.
          </p>

          <label className="mt-5 block text-sm font-medium text-slate-900">
            Description
          </label>
          <textarea
            value={endpoint.description || 'No description provided.'}
            readOnly
            aria-label="Description (read only)"
            rows={5}
            className="mt-2 w-full cursor-default resize-none rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm leading-5 text-slate-800 outline-none selection:bg-orange-100 selection:text-slate-900"
          />

          <div className="mt-5 rounded-lg border border-slate-200 bg-slate-50 p-3 text-xs leading-5 text-slate-600">
            Method, route, description, and authentication are fixed for now.
            This page cannot modify or expose a generated endpoint.
          </div>
        </aside>
      </main>
    </div>
  );
}
