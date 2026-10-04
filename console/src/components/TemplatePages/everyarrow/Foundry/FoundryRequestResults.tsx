import { useMemo, useState } from 'react';
import { parseFoundryDisplayJson } from './foundryJson';
import { useFoundryProjectEndpoint } from '../../../../hooks/useFoundryConsole';
import { ServiceDataStoreGrid } from '../../../../serviceDataStore/ServiceDataStoreGrid';
import { ServiceDataStore } from '../../../../serviceDataStore/ServiceDataStore';
import type { ServiceDataRow, ServiceDataStoreClient, ServiceDataStoreDefinition } from '../../../../serviceDataStore/types';
import { sendFoundryRequest, type FoundryBrowserRequest, type FoundryBrowserResponse } from './sendFoundryRequest';

export interface FoundrySentRequest {
  request: FoundryBrowserRequest;
  response: FoundryBrowserResponse;
}

function record(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

export function readFoundryPage(body: string): { data: ServiceDataRow[]; pagination: Record<string, unknown> } | undefined {
  let value: unknown;
  try { value = parseFoundryDisplayJson(body); } catch { return undefined; }
  if (!record(value) || !Array.isArray(value.data) || !value.data.every(record) || !record(value.pagination)) return undefined;
  return { data: value.data, pagination: value.pagination };
}

/** Display identities are page positions, never inferred database primary keys. */
export function foundryDisplayPage(page: { data: ServiceDataRow[]; pagination: Record<string, unknown> }) {
  const offset = (Number(page.pagination.page) - 1) * Number(page.pagination.page_size);
  return { pagination: page.pagination, data: page.data.map((row, index) => ({
    rowPosition: offset + index,
    ...Object.fromEntries(Object.entries(row).map(([field, value]) => [`value:${field}`, value])),
  })) };
}

interface FoundryRequestResultsProps {
  projectId: string;
  endpointId: string | undefined;
  sent: FoundrySentRequest;
  onResponse: (response: FoundryBrowserResponse) => void;
}

export default function FoundryRequestResults(props: FoundryRequestResultsProps) {
  const { sent } = props;
  if (sent.request.method !== 'GET' || sent.response.status < 200 || sent.response.status >= 300
    || !readFoundryPage(sent.response.body)) return null;
  return <FoundryResultsContract {...props} />;
}

function FoundryResultsContract({ projectId, endpointId, sent, onResponse }: FoundryRequestResultsProps) {
  const { data, error, isLoading } = useFoundryProjectEndpoint(projectId, endpointId);
  if (isLoading) return <p>Loading result contract...</p>;
  if (error || !data || data.id !== endpointId || data.project_id !== projectId) {
    return <p role="alert">Result contract could not be loaded.</p>;
  }
  const schema = data.request_schema;
  if (!schema || !record(schema.properties) || !record(schema.properties.page_size)) return null;
  return <FoundryPagedResults sent={sent} schema={schema} onResponse={onResponse} />;
}

export function FoundryPagedResults({ sent, schema, onResponse }: {
  sent: FoundrySentRequest;
  schema: Record<string, unknown>;
  onResponse: (response: FoundryBrowserResponse) => void;
}) {
  const [resultFields, setResultFields] = useState<string[]>(() =>
    [...new Set(readFoundryPage(sent.response.body)?.data.flatMap(row => Object.keys(row)) ?? [])]);
  const definition = useMemo<ServiceDataStoreDefinition<ServiceDataRow>>(() => {
    const page = readFoundryPage(sent.response.body);
    const fields = new Set(page?.data.flatMap(row => Object.keys(row)) ?? []);
    return {
      name: 'Request results', key: ['rowPosition'],
      services: { retrieve: { type: sent.request.url, requestSchema: schema } },
      columns: [...fields].map(field => ({ field: `value:${field}`, title: field,
        editable: false, filterable: false, sortable: false })),
    };
  }, [sent, schema]);
  const client = useMemo<ServiceDataStoreClient>(() => ({
    async execute(_binding, params, controller) {
      const queryParameters = sent.request.queryParameters.filter(parameter =>
        parameter.key !== 'page' && parameter.key !== 'page_size');
      for (const key of ['page', 'page_size']) {
        if (params[key] !== undefined) queryParameters.push({ key, value: String(params[key]), disabled: false });
      }
      const response = await sendFoundryRequest({ ...sent.request, queryParameters }, controller?.signal);
      controller?.signal.throwIfAborted();
      onResponse(response);
      if (response.status < 200 || response.status >= 300) throw new Error(`Request failed: ${response.status} ${response.statusText}`);
      const page = readFoundryPage(response.body);
      if (!page) throw new Error('Expected a generated paged response.');
      const fields = [...new Set(page.data.flatMap(row => Object.keys(row)))];
      if (fields.length) setResultFields(previous =>
        JSON.stringify(previous) === JSON.stringify(fields) ? previous : fields);
      return foundryDisplayPage(page);
    },
  }), [sent, onResponse]);
  const store = useMemo(() => new ServiceDataStore(definition, client), [definition, client]);
  const displayDefinition = useMemo(() => ({ ...definition, columns: resultFields.map(field => ({
    field: `value:${field}`, title: field, editable: false, filterable: false, sortable: false,
  })) }), [definition, resultFields]);
  return <section aria-label="Paged request results">
    <h2 className="font-semibold mb-2">Results</h2>
    <ServiceDataStoreGrid definition={displayDefinition} dataStore={store} serverPaging />
  </section>;
}
