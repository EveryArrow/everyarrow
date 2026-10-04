import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';

const { useFoundryProjectEndpoint } = vi.hoisted(() => ({
  useFoundryProjectEndpoint: vi.fn(),
}));

vi.mock('../../../../hooks/useFoundryConsole', () => ({
  useFoundryProjectEndpoint,
}));

import EndpointDetail from './EndpointDetail';

describe('Foundry endpoint detail', () => {
  it('renders the explicitly project-scoped endpoint without navigation', () => {
    useFoundryProjectEndpoint.mockReturnValue({
      data: {
        id: 'endpoint-1',
        project_id: 'project-1',
        project_name: 'Payments',
        service_type: 'foundry.payments.orders.list',
        http_method: 'POST',
        route_path: '/foundry/generated/payments-project-1/orders',
        db_function: 'orders_list',
        schema_name: 'sales',
        description: 'List orders',
        authentication_required: true,
        request_schema: {
          $schema: 'https://json-schema.org/draft/2020-12/schema',
          type: 'object',
          properties: {
            status: { type: 'string' },
          },
        },
        function: {
          oid: '101',
          arguments: 'jsonb',
          result: 'jsonb',
          definition: 'CREATE FUNCTION sales.orders_list(jsonb)',
        },
      },
      error: undefined,
      isLoading: false,
    });

    const markup = renderToStaticMarkup(
      <EndpointDetail
        projectId="project-1"
        endpointId="endpoint-1"
        onBack={vi.fn()}
      />
    );

    expect(useFoundryProjectEndpoint).toHaveBeenCalledWith(
      'project-1',
      'endpoint-1'
    );
    expect(markup).toContain('sales.orders_list');
    expect(markup).toContain('Schema');
    expect(markup).toContain('Database Function');
    expect(markup).toContain('&quot;status&quot;');
    expect(markup).toContain('aria-selected="true"');
    expect(markup).toContain('CREATE FUNCTION sales.orders_list(jsonb)');
    expect(markup).toContain('Read only');
  });

  it('falls back to the database function for endpoints generated before schemas were stored', () => {
    useFoundryProjectEndpoint.mockReturnValue({
      data: {
        id: 'endpoint-legacy',
        project_id: 'project-1',
        project_name: 'Payments',
        service_type: 'foundry.payments.orders.list',
        http_method: 'POST',
        route_path: '/foundry/generated/payments-project-1/orders',
        db_function: 'orders_list',
        schema_name: 'sales',
        description: 'List orders',
        authentication_required: true,
        function: {
          oid: '101',
          arguments: 'jsonb',
          result: 'jsonb',
          definition: 'CREATE FUNCTION sales.orders_list(jsonb)',
        },
      },
      error: undefined,
      isLoading: false,
    });

    const markup = renderToStaticMarkup(
      <EndpointDetail
        projectId="project-1"
        endpointId="endpoint-legacy"
        onBack={vi.fn()}
      />
    );

    expect(markup).toContain('Schema');
    expect(markup).toContain('disabled=""');
    expect(markup).toContain('aria-label="Database function"');
    expect(markup).not.toContain('aria-label="Database function" hidden=""');
  });
});
