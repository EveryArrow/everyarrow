import { describe, expect, it } from 'vitest';

import { isMatrixSupportedServer, matrixSupportLabel } from './connectorSupport';

describe('connectorSupport', () => {
  it.each([
    { id: 16, name: 'SFTP' },
    { id: 18, name: 'LocalFile' },
  ])('recognizes $name by its canonical connector ID', (server) => {
    expect(isMatrixSupportedServer(server)).toBe(true);
    expect(matrixSupportLabel(server)).toBe('Supported');
  });

  it.each(['sftp', 'localfile'])('recognizes %s by normalized connector name', (name) => {
    expect(isMatrixSupportedServer({ name })).toBe(true);
  });
});
