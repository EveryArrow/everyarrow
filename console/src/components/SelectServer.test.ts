import { describe, expect, it } from 'vitest';
import type CustomerServer from '../models/everyarrow/CustomerServer';
import type { SupportedServer } from '../models/everyarrow/SupportedServer';
import {
  canSelectSavedConnection,
  filterCustomerServersBySupportedServer,
  filterSupportedServersByPredicate,
} from './serverFilters';

const supportedServers = [
  { id: 1, name: 'PostgreSQL', icon: '', type: 'Database', properties: [] },
  { id: 2, name: 'S3', icon: '', type: 'File', properties: [] },
] as SupportedServer[];

const customerServers = [
  { id: 10, name: 'Database source', supported_server_id: 1 },
  { id: 20, name: 'Object store', supported_server_id: 2 },
] as CustomerServer[];

describe('SelectServer filtering', () => {
  it('uses canonical connector type metadata to keep database connections only', () => {
    const filtered = filterCustomerServersBySupportedServer(
      customerServers,
      supportedServers,
      (server) => server.type === 'Database'
    );

    expect(filtered.map((server) => server.id)).toEqual([10]);
  });

  it('preserves all connections when a consumer does not opt into filtering', () => {
    expect(
      filterCustomerServersBySupportedServer(customerServers, supportedServers)
    ).toEqual(customerServers);
  });

  it('keeps the Foundry database filter consistent for saved and new connections', () => {
    const databaseOnly = (server: SupportedServer) =>
      server.type === 'Database';
    expect(
      filterCustomerServersBySupportedServer(
        customerServers,
        supportedServers,
        databaseOnly
      ).map((server) => server.id)
    ).toEqual([10]);
    expect(
      filterSupportedServersByPredicate(supportedServers, databaseOnly).map(
        (server) => server.id
      )
    ).toEqual([1]);
  });

  it('lets the DITTOE wizard ask the backend about an authorized saved connection', () => {
    const outsideLegacyMatrix = {
      id: 700,
      name: 'Registered connector',
      supported_server_id: 701,
    } as CustomerServer;
    expect(canSelectSavedConnection(outsideLegacyMatrix)).toBe(false);
    expect(canSelectSavedConnection(outsideLegacyMatrix, true)).toBe(true);
  });
});
