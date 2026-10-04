import { useFoundryProjectEndpoint, type FoundryEndpoint } from '../../../../hooks/useFoundryConsole';
import { normalizeFoundryRoutePath } from './foundryRoutes';
import type { PostmanItemBody } from './PostmanViewer';

export function findFoundryEndpoint(
  request: PostmanItemBody, endpoints: FoundryEndpoint[], projectRoutePrefix: string
): FoundryEndpoint | undefined {
  const url = request.request?.url;
  const raw = typeof url === 'string' ? url : url?.raw;
  if (!raw) return undefined;
  let path: string;
  try {
    path = new URL(raw.replace('{{baseUrl}}', 'https://example.invalid'), 'https://example.invalid').pathname;
  } catch {
    return undefined;
  }
  const matches = endpoints.filter(endpoint =>
    endpoint.http_method.toUpperCase() === (request.request?.method ?? 'GET').toUpperCase() &&
    normalizeFoundryRoutePath(endpoint.route_path, projectRoutePrefix) === path
  );
  return matches.length === 1 ? matches[0] : undefined;
}

export function findFoundryRequest(items: unknown, endpointId: string,
  endpoints: FoundryEndpoint[], projectRoutePrefix: string): PostmanItemBody | undefined {
  const matches: PostmanItemBody[] = [];
  const visit = (entries: unknown) => {
    if (!Array.isArray(entries)) return;
    for (const entry of entries) {
      if (!entry || typeof entry !== 'object') continue;
      const item = entry as PostmanItemBody;
      if (item.request && findFoundryEndpoint(item, endpoints, projectRoutePrefix)?.id === endpointId) matches.push(item);
      visit(item.item);
    }
  };
  visit(items);
  return matches.length === 1 ? matches[0] : undefined;
}

export default function FoundryEndpointDefinition({ projectId, endpointId, tab }: {
  projectId: string;
  endpointId: string | undefined;
  tab: 'schema' | 'function';
}) {
  const { data, error, isLoading } = useFoundryProjectEndpoint(projectId, endpointId);
  if (!endpointId) return <p className="p-6">This request could not be matched to one project endpoint.</p>;
  if (isLoading) return <p className="p-6">Loading endpoint definition...</p>;
  if (error || !data || data.id !== endpointId || data.project_id !== projectId) {
    return <p role="alert" className="p-6">{error?.message || 'Endpoint definition could not be loaded.'}</p>;
  }
  const content = tab === 'schema'
    ? data.request_schema ? JSON.stringify(data.request_schema, null, 2) : ''
    : data.function.definition;
  return (
    <section className="min-w-0 p-6 space-y-4">
      <div className="flex items-center justify-between gap-4">
        <h2 className="font-semibold">{data.db_function}</h2>
        <button type="button" disabled={!content} onClick={() => navigator.clipboard.writeText(content)}
          className="rounded border border-border px-3 py-1.5 text-sm disabled:opacity-50">
          {tab === 'schema' ? 'Copy schema' : 'Copy SQL'}
        </button>
      </div>
      <dl className="text-sm space-y-2">
        <div><dt className="font-semibold">Service type</dt><dd className="font-mono break-all">{data.service_type}</dd></div>
        <div><dt className="font-semibold">Method and route</dt><dd className="font-mono break-all">{data.http_method} {data.route_path}</dd></div>
        <div><dt className="font-semibold">Description</dt><dd>{data.description || 'No description'}</dd></div>
        <div><dt className="font-semibold">Authentication</dt><dd>Platform authentication required</dd></div>
      </dl>
      {tab === 'function' && (
        <dl className="text-sm space-y-2">
          <div><dt className="font-semibold">Arguments</dt><dd className="font-mono">{data.function.arguments || 'none'}</dd></div>
          <div><dt className="font-semibold">Returns</dt><dd className="font-mono">{data.function.result}</dd></div>
        </dl>
      )}
      {content ? <pre className="overflow-auto bg-slate-950 p-5 text-sm text-slate-100"><code>{content}</code></pre>
        : <p>No generated request schema is available for this endpoint.</p>}
    </section>
  );
}
