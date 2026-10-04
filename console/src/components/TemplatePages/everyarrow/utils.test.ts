import { beforeEach, describe, expect, it, vi } from 'vitest';
import { toast } from 'sonner';
import {
  createSQLMirrorPipelineMetadataList,
  validateConnectionParams,
} from './utils';
import { SupportedServer } from '../../../models/everyarrow/SupportedServer';
import type { Resource } from '../../../models/everyarrow/Resource';
import type { Server } from '../../../models/everyarrow/Server';
import type { ResourceMapping } from '../../../components/ResourceMapping';

vi.mock('sonner', () => ({
  toast: {
    error: vi.fn(),
  },
}));

vi.mock('../../../hooks/useBackend', () => ({
  sendEvent: vi.fn(),
  sendQuery: vi.fn(),
}));

const supportedServer: SupportedServer = {
  id: 22,
  name: 'PostgreSQL',
  icon: '',
  type: 'Database',
  properties: [],
};

describe('validateConnectionParams', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('accepts scalar connection properties returned by JSON', () => {
    expect(
      validateConnectionParams('PostgreSQL', supportedServer, {
        host: 'postgres',
        port: 5432,
        encrypted: false,
      })
    ).toBe(true);
  });

  it('rejects null and structured connection properties without throwing', () => {
    expect(
      validateConnectionParams('PostgreSQL', supportedServer, {
        host: null,
        metadata: {},
      })
    ).toBe(false);
    expect(toast.error).toHaveBeenCalledWith(
      'host, metadata must not be empty'
    );
  });
});

describe('createSQLMirrorPipelineMetadataList', () => {
  const sourceServer: Server = {
    id: 1,
    name: 'AdventureWorks S3 Stage',
    type: 'File',
    connectionDetails: { bucket: 'everyarrow-demo' },
    additionalProperties: null,
  };

  const targetServer: Server = {
    id: 2,
    name: 'AdventureWorks BigQuery Target',
    type: 'API',
    connectionDetails: { apiType: 'BigQueryServer' },
    additionalProperties: null,
  };

  const sourceResource: Resource = {
    resourceID: 17,
    resourceName: 'salesorderheader.csv',
    server: sourceServer,
    serverType: { id: 7, name: 'S3' },
    resourceProperties: { bucket: 'everyarrow-demo' },
    fields: [
      {
        name: 'salesorderid',
        dataType: 'Integer',
        isNullable: false,
      },
    ],
    strategy: 'Full',
  };

  const syntheticBigQueryMapping: ResourceMapping = {
    sourceResourceId: '17',
    sourceResourceName: 'salesorderheader.csv',
    sourceSchema: 'everyarrow-demo',
    targetResourceId: '',
    targetResourceName: 'salesorderheader',
    targetSchema: 'everyarrow_demo_0_6_5',
    pipelineName:
      'AdventureWorks S3 Stage-salesorderheader.csv to AdventureWorks BigQuery Target-salesorderheader Pipeline',
  };

  it('creates a synthetic BigQuery target from the live API server shape', () => {
    const [pipeline] = createSQLMirrorPipelineMetadataList(
      [sourceResource],
      [],
      targetServer,
      [syntheticBigQueryMapping]
    );

    expect(pipeline).toBeDefined();
    expect(pipeline.targetResourceToProcess.resourceName).toBe(
      'salesorderheader'
    );
    expect(pipeline.targetResourceToProcess.resourceProperties).toEqual({
      dataset: 'everyarrow_demo_0_6_5',
    });
    expect(pipeline.S2TMap).toHaveLength(1);
    expect(pipeline.S2TMap[0].targetField.name).toBe('salesorderid');
  });

  it('matches a source by location and name when its discovery ID changes', () => {
    const refreshedSource = { ...sourceResource, resourceID: 88 };
    const [pipeline] = createSQLMirrorPipelineMetadataList(
      [refreshedSource],
      [],
      targetServer,
      [syntheticBigQueryMapping]
    );

    expect(pipeline.sourceResourceToProcess.resourceID).toBe(88);
    expect(pipeline.targetResourceToProcess.resourceName).toBe(
      'salesorderheader'
    );
  });

  it('rejects an ambiguous source identity when discovery IDs changed', () => {
    const refreshedSource = { ...sourceResource, resourceID: 88 };
    expect(() =>
      createSQLMirrorPipelineMetadataList(
        [refreshedSource],
        [],
        targetServer,
        [
          syntheticBigQueryMapping,
          { ...syntheticBigQueryMapping, sourceResourceId: '18' },
        ]
      )
    ).toThrow('Source mapping is ambiguous');
  });

  it('preserves an existing BigQuery target resource match', () => {
    const existingTarget: Resource = {
      resourceID: 29,
      resourceName: 'salesorderheader',
      server: targetServer,
      serverType: { id: 8, name: 'BigQuery' },
      resourceProperties: { dataset: 'existing_dataset' },
      fields: sourceResource.fields.map((field) => ({ ...field })),
      strategy: 'Full',
    };

    const [pipeline] = createSQLMirrorPipelineMetadataList(
      [sourceResource],
      [existingTarget],
      targetServer,
      [{ ...syntheticBigQueryMapping, targetResourceId: '29' }]
    );

    expect(pipeline.targetResourceToProcess.resourceID).toBe(29);
    expect(pipeline.targetResourceToProcess.resourceProperties).toEqual({
      dataset: 'existing_dataset',
    });
  });

  it('creates a synthetic PostgreSQL target definition from source fields', () => {
    const postgreSQLTarget: Server = {
      id: 3,
      name: 'AdventureWorks PostgreSQL Target',
      type: 'Database',
      connectionDetails: { databaseType: 'PostgreSQL' },
      additionalProperties: null,
    };
    const mapping: ResourceMapping = {
      sourceResourceId: '17',
      sourceResourceName: 'salesorderheader.csv',
      sourceSchema: 'everyarrow-demo',
      targetResourceId: '',
      targetResourceName: 'salesorderheader',
      targetSchema: 'demo_target',
      pipelineName: 'Copy sales order headers',
    };

    const [pipeline] = createSQLMirrorPipelineMetadataList(
      [sourceResource],
      [],
      postgreSQLTarget,
      [mapping]
    );

    expect(pipeline.shortName).toBe('Copy sales order headers');
    expect(pipeline.targetResourceToProcess.resourceName).toBe(
      'salesorderheader'
    );
    expect(pipeline.targetResourceToProcess.resourceProperties).toEqual({
      schema: 'demo_target',
    });
    expect(pipeline.targetResourceToProcess.fields).toEqual(
      sourceResource.fields
    );
    expect(pipeline.S2TMap).toHaveLength(1);
  });
});
