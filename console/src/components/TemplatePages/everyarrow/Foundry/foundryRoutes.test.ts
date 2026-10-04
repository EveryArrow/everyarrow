import { describe, expect, it } from 'vitest';
import {
  buildFoundryProjectRoutePrefix,
  foundryEndpointWorkspaceUrl,
  normalizeFoundryPostmanCollection,
  normalizeFoundryRoutePath,
} from './foundryRoutes';

describe('Foundry generated routes', () => {
  it('preserves scoped endpoint links without treating identifier text as URL parameters', () => {
    const url = new URL(foundryEndpointWorkspaceUrl('project-a', 'endpoint&project_id=other'), 'https://example.invalid');
    expect(url.pathname).toBe('/foundry');
    expect(url.searchParams.get('view')).toBe('endpoint');
    expect(url.searchParams.get('project_id')).toBe('project-a');
    expect(url.searchParams.get('projectId')).toBe('project-a');
    expect(url.searchParams.get('endpointId')).toBe('endpoint&project_id=other');
  });
  const prefix = '/foundry/generated/demo-e-com-424b8b54';

  it('builds the same project namespace as the Foundry plugin', () => {
    expect(
      buildFoundryProjectRoutePrefix(
        '424b8b54-6e7a-49a2-be8c-80f6b1f70162',
        'demo-e-com'
      )
    ).toBe(prefix);
  });

  it('preserves authoritative routes without adding a computed prefix', () => {
    expect(normalizeFoundryRoutePath('/medications-insert', prefix)).toBe(
      '/medications-insert'
    );
    expect(
      normalizeFoundryRoutePath(`${prefix}/medications-insert`, prefix)
    ).toBe(`${prefix}/medications-insert`);
    expect(normalizeFoundryRoutePath('/demo/sales/customer', prefix)).toBe('/demo/sales/customer');
  });

  it('normalizes legacy Postman requests without mutating the source', () => {
    const source = {
      item: [
        {
          request: {
            url: {
              raw: '{{baseUrl}}/medications-insert',
              host: ['{{baseUrl}}'],
              path: ['medications-insert'],
            },
          },
        },
      ],
    };

    const normalized = normalizeFoundryPostmanCollection(source, prefix);

    expect(normalized.item[0].request.url.raw).toBe(
      '{{baseUrl}}/medications-insert'
    );
    expect(normalized.item[0].request.url.path).toEqual([
      'medications-insert',
    ]);
    expect(source.item[0].request.url.raw).toBe('{{baseUrl}}/medications-insert');
  });

  it('preserves query encoding and repeated keys without putting them in path segments', () => {
    const source = {
      item: [{ request: { url: {
        raw: '{{baseUrl}}/items-select-many?ids=a%2Fb&ids=c%26d#response',
        path: ['items-select-many'],
        query: [{ key: 'ids', value: 'a/b' }, { key: 'ids', value: 'c&d' }],
      } } }],
    };
    const normalized = normalizeFoundryPostmanCollection(source, prefix);
    expect(normalized.item[0].request.url.raw).toBe(
      '{{baseUrl}}/items-select-many?ids=a%2Fb&ids=c%26d#response'
    );
    expect(normalized.item[0].request.url.path).toEqual([
      'items-select-many',
    ]);
    expect(normalized.item[0].request.url.query).toEqual(source.item[0].request.url.query);
    expect(source.item[0].request.url.path).toEqual(['items-select-many']);
  });
});
