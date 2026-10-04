import { readFileSync } from 'node:fs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

const { sendQuery, sendEvent } = vi.hoisted(() => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));

vi.mock('../hooks/useBackend', () => ({ sendQuery, sendEvent }));

import {
  importConnectionManifest,
  parseConnectionManifest,
  type ConnectionManifest,
} from './connectionManifestService';

const manifest: ConnectionManifest = {
  schemaVersion: 1,
  connections: [
    {
      name: 'Source',
      serverType: 'PostgreSQL',
      connectionDetails: {
        host: '127.0.0.1',
        password: { $env: 'EA_SOURCE_PASSWORD' },
      },
    },
  ],
};

const result = {
  status: 'success',
  valid: true,
  applied: false,
  correlationId: 'correlation-1',
  connections: [],
  errors: [],
};

describe('connection manifest service', () => {
  beforeEach(() => {
    sendQuery.mockReset();
    sendEvent.mockReset();
  });

  it('parses JSON without interpreting connection values in the browser', () => {
    expect(parseConnectionManifest(JSON.stringify(manifest))).toEqual(manifest);
    expect(() => parseConnectionManifest('{')).toThrow(
      'The selected file is not valid JSON.'
    );
  });

  it('ships an importable sample without embedded credentials', () => {
    const sample = parseConnectionManifest(
      readFileSync(
        new URL(
          '../../public/examples/everyarrow-connections.sample.json',
          import.meta.url
        ),
        'utf8'
      )
    );

    expect(sample.schemaVersion).toBe(1);
    expect(sample.connections.map(({ serverType }) => serverType)).toEqual([
      'PostgreSQL',
      'BigQuery',
      'S3',
      'S3',
      'Snowflake',
    ]);
    expect(sample.connections[0].connectionDetails).toMatchObject({
      port: 5433,
      database: 'marketing',
      password: { $env: 'EA_CONNECTION_MARKETING_POSTGRES_PASSWORD' },
    });
    expect(sample.connections[1].connectionDetails).toMatchObject({
      project: 'connectortest-468901',
      key: { $env: 'EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY' },
    });
    expect(
      sample.connections
        .filter(({ serverType }) => serverType === 'S3')
        .map(({ connectionDetails }) => connectionDetails.bucket)
    ).toEqual(['adventure-works-source', 'adventure-works-target-bucket']);

    const manifestText = JSON.stringify(sample);
    expect(manifestText).not.toMatch(/AKIA[0-9A-Z]{16}/);
    expect(manifestText).not.toContain('private_key');
  });

  it('imports in the current project scope', async () => {
    sendEvent.mockResolvedValue({ ...result, applied: true });

    await importConnectionManifest('project-1', manifest);

    expect(sendQuery).not.toHaveBeenCalled();
    expect(sendEvent).toHaveBeenCalledWith(expect.any(AbortController), {
      type: 'import_connection_manifest',
      params: { project_id: 'project-1', manifest },
    });
  });
});
