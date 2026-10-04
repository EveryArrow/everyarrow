import { describe, expect, it } from 'vitest';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { buildServer } from '.';

describe('buildServer', () => {
  it('restores the runtime discriminator for a saved database connection', () => {
    const supportedServer: SupportedServer = {
      id: 22,
      name: 'PostgreSQL',
      icon: 'SiPostgresql',
      type: 'Database',
      properties: [],
    };

    const server = buildServer(supportedServer, 'Commerce database', {
      host: 'postgres',
    });

    expect(server.connectionDetails.databaseType).toBe('PostgreSQLServer');
  });
});
