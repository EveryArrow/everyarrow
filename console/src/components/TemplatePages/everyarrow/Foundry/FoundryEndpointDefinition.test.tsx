import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import type { FoundryEndpoint } from '../../../../hooks/useFoundryConsole';

const { useFoundryProjectEndpoint } = vi.hoisted(() => ({ useFoundryProjectEndpoint: vi.fn() }));
vi.mock('../../../../hooks/useFoundryConsole', () => ({ useFoundryProjectEndpoint }));
import FoundryEndpointDefinition, { findFoundryEndpoint, findFoundryRequest } from './FoundryEndpointDefinition';

const endpoint: FoundryEndpoint = {
  id: 'endpoint-1', service_type: 'orders', http_method: 'GET', route_path: '/demo/sales/orders',
  db_function: 'orders_select_all', schema_name: 'sales', description: '',
};

describe('Endpoint workspace definition binding', () => {
  it('resolves an endpoint ID through nested collection entries and rejects ambiguous links', () => {
    const request = { name: 'Orders', request: { method: 'GET', url: '{{baseUrl}}/demo/sales/orders' } };
    const items = [{ name: 'Folder', item: [request] }];
    expect(findFoundryRequest(items, endpoint.id, [endpoint], '/foundry/generated/project')).toBe(request);
    expect(findFoundryRequest(items, 'other-id', [endpoint], '/foundry/generated/project')).toBeUndefined();
    expect(findFoundryRequest([request, request], endpoint.id, [endpoint], '/foundry/generated/project')).toBeUndefined();
  });
  it('matches canonical method and route, ignoring query values rather than guessing from names', () => {
    const request = { name: 'Same function name', request: { method: 'GET', url: {
      raw: '{{baseUrl}}/demo/sales/orders?name=Jane',
    } } };
    expect(findFoundryEndpoint(request, [endpoint], '/foundry/generated/project')).toBe(endpoint);
    expect(findFoundryEndpoint(request, [{ ...endpoint, http_method: 'POST' }], '/foundry/generated/project')).toBeUndefined();
    expect(findFoundryEndpoint(request, [endpoint, { ...endpoint, id: 'duplicate' }], '/foundry/generated/project')).toBeUndefined();
  });

  it('uses the existing scoped query and suppresses a mismatched project result', () => {
    useFoundryProjectEndpoint.mockReturnValue({ data: {
      ...endpoint, project_id: 'other-project', request_schema: { secret: 'wrong-project' },
      function: { definition: 'wrong SQL', arguments: 'json', result: 'json' },
    } });
    const html = renderToStaticMarkup(<FoundryEndpointDefinition projectId="project-1" endpointId="endpoint-1" tab="schema" />);
    expect(useFoundryProjectEndpoint).toHaveBeenCalledWith('project-1', 'endpoint-1');
    expect(html).toContain('could not be loaded');
    expect(html).not.toContain('wrong-project');
  });

  it('renders the canonical schema and SQL without enabling edits', () => {
    useFoundryProjectEndpoint.mockReturnValue({ data: {
      ...endpoint, project_id: 'project-1', request_schema: { type: 'object' },
      function: { definition: 'SELECT original_definition', arguments: 'params json', result: 'json' },
    } });
    const schema = renderToStaticMarkup(<FoundryEndpointDefinition projectId="project-1" endpointId="endpoint-1" tab="schema" />);
    const sql = renderToStaticMarkup(<FoundryEndpointDefinition projectId="project-1" endpointId="endpoint-1" tab="function" />);
    expect(schema).toContain('&quot;type&quot;');
    expect(schema).toContain('Service type');
    expect(schema).toContain(endpoint.service_type);
    expect(sql).toContain('SELECT original_definition');
    expect(sql).toContain('params json');
    expect(sql).not.toContain('<textarea');
  });
});
