import { beforeAll, describe, expect, it, vi } from 'vitest';
import type { Resource } from '../models/everyarrow/Resource';
import type { ResourceMapping } from './ResourceMapping';

vi.mock('./OrchestrationNameInput', () => ({ default: () => null }));
vi.mock('./CircularProgressGauge', () => ({ default: () => null }));
vi.mock('../hooks/useServerResources', () => ({
  default: () => ({ data: undefined, error: undefined }),
}));
vi.mock('../utils', () => ({ buildServer: vi.fn() }));

let createInitialResourceMappings: (
  sourceServerResources: Resource[],
  targetServerResources: Resource[],
  sourceServerName: string | null,
  targetServerName: string | null,
  sourceServerType: string | undefined | null,
  targetServerType: string | undefined | null,
  targetServerConnectionDetails?: Record<string, string>
) => ResourceMapping[];
let validateResourceMappings: (
  mappings: ResourceMapping[],
  targetServerType?: string | null
) => { valid: boolean; message: string };
let validateOrchestrationMappingsForSubmit: (
  mappings: ResourceMapping[],
  targetServerType: string | undefined | null,
  orchestrationName: string
) => { valid: boolean; message: string };

beforeAll(async () => {
  vi.stubGlobal('window', {
    __RUNTIME_CONFIG__: {
      VITE_KEYCLOAK_URL: 'http://localhost',
      VITE_KEYCLOAK_REALM: 'test',
      VITE_KEYCLOAK_CLIENT_ID: 'test',
    },
  });
  ({
    createInitialResourceMappings,
    validateResourceMappings,
    validateOrchestrationMappingsForSubmit,
  } = await import('./ResourceMapping'));
});

const sourceResource: Resource = {
  server: { id: 1, name: 'Test', type: 'Database', connectionDetails: {}, additionalProperties: null },
  serverType: { id: 1, name: 'Database' },
  fields: [],
  strategy: '',
  resourceID: 17,
  resourceName: 'orders',
  resourceProperties: { schema: 'source_schema' },
};

const bigQueryResource: Resource = {
  server: { id: 1, name: 'Test', type: 'Database', connectionDetails: {}, additionalProperties: null },
  serverType: { id: 1, name: 'Database' },
  fields: [],
  strategy: '',
  resourceID: 29,
  resourceName: 'orders',
  resourceProperties: { dataset: 'existing_dataset' },
};

const s3SourceResource: Resource = {
  server: { id: 1, name: 'Test', type: 'Database', connectionDetails: {}, additionalProperties: null },
  serverType: { id: 1, name: 'Database' },
  fields: [],
  strategy: '',
  resourceID: 31,
  resourceName: 'orders.csv',
  resourceProperties: { bucket: 'everyarrow-demo-bucket' },
};

describe('createInitialResourceMappings', () => {
  it('uses the target connection schema for a synthetic database target', () => {
    const [mapping] = createInitialResourceMappings(
      [sourceResource],
      [],
      'Source PostgreSQL',
      'Target PostgreSQL',
      'PostgreSQL',
      'PostgreSQL',
      { schema: 'target_schema' }
    );

    expect(mapping.sourceSchema).toBe('source_schema');
    expect(mapping.targetSchema).toBe('target_schema');
    expect(mapping.targetResourceName).toBe('orders');
  });

  it('falls back to the source schema when the target has no configured schema', () => {
    const [mapping] = createInitialResourceMappings(
      [sourceResource],
      [],
      'Source PostgreSQL',
      'Target PostgreSQL',
      'PostgreSQL',
      'PostgreSQL'
    );

    expect(mapping.targetSchema).toBe('source_schema');
  });

  it('creates a BigQuery target mapping in the configured dataset', () => {
    const [mapping] = createInitialResourceMappings(
      [s3SourceResource],
      [],
      'AdventureWorks S3',
      'Demo BigQuery',
      'S3',
      'BigQuery',
      { dataset: 'everyarrow_demo_0_6_5' }
    );

    expect(mapping.targetResourceId).toBe('');
    expect(mapping.targetResourceName).toBe('orders');
    expect(mapping.targetSchema).toBe('everyarrow_demo_0_6_5');
  });

  it('keeps matching an existing BigQuery table by name', () => {
    const [mapping] = createInitialResourceMappings(
      [s3SourceResource],
      [bigQueryResource],
      'AdventureWorks S3',
      'Demo BigQuery',
      'S3',
      'BigQuery',
      { dataset: 'everyarrow_demo_0_6_5' }
    );

    expect(mapping.targetResourceId).toBe('29');
    expect(mapping.targetResourceName).toBe('orders');
    expect(mapping.targetSchema).toBe('existing_dataset');
  });

  it('uses the configured S3 prefix for a synthetic CSV target', () => {
    const [mapping] = createInitialResourceMappings(
      [sourceResource],
      [],
      'AdventureWorks PostgreSQL',
      'AdventureWorks S3',
      'PostgreSQL',
      'S3',
      { s3Prefix: 'everyarrow-demo/0-6-5/test-run/' }
    );

    expect(mapping.targetResourceName).toBe(
      'everyarrow-demo/0-6-5/test-run/orders.csv'
    );
  });

  it('requires a resource-level dataset for synthetic BigQuery targets', () => {
    const mappings = createInitialResourceMappings(
      [s3SourceResource],
      [],
      'AdventureWorks S3',
      'Demo BigQuery',
      'S3',
      'BigQuery'
    );

    expect(validateResourceMappings(mappings, 'BigQuery')).toEqual({
      valid: false,
      message: 'Enter the target BigQuery dataset before continuing.',
    });
    expect(
      validateOrchestrationMappingsForSubmit(
        mappings,
        'BigQuery',
        'Copy orders'
      )
    ).toEqual({
      valid: false,
      message: 'Enter the target BigQuery dataset before continuing.',
    });
  });

  it('accepts a source-derived PostgreSQL target when discovery is empty', () => {
    const mappings = createInitialResourceMappings(
      [sourceResource],
      [],
      'AdventureWorks PostgreSQL Source',
      'AdventureWorks PostgreSQL Target',
      'PostgreSQL',
      'PostgreSQL',
      { schema: 'demo_target' }
    );

    expect(validateResourceMappings(mappings, 'PostgreSQL')).toEqual({
      valid: true,
      message: '',
    });
    expect(mappings[0]).toMatchObject({
      targetResourceId: '',
      targetResourceName: 'orders',
      targetSchema: 'demo_target',
    });
  });
});
