import { describe, expect, it } from 'vitest';
import { isLocalServiceProxyMode } from './requestAuthMode';

describe('isLocalServiceProxyMode', () => {
  it('allows the local Vite proxy to own service authentication', () => {
    expect(
      isLocalServiceProxyMode(
        'local_service_key',
        'http://127.0.0.1:3000',
        true
      )
    ).toBe(true);
  });

  it('defaults to OIDC', () => {
    expect(
      isLocalServiceProxyMode(
        undefined,
        'https://dev.backend.everyarrow.io',
        false
      )
    ).toBe(false);
  });

  it('rejects local service mode in production', () => {
    expect(() =>
      isLocalServiceProxyMode(
        'local_service_key',
        'http://127.0.0.1:3000',
        false
      )
    ).toThrow(/production builds/);
  });

  it('rejects local service mode with a remote backend', () => {
    expect(() =>
      isLocalServiceProxyMode(
        'local_service_key',
        'https://dev.backend.everyarrow.io',
        true
      )
    ).toThrow(/loopback/);
  });
});
