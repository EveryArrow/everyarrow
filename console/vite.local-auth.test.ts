import { describe, expect, it } from 'vitest';
import {
  assertLoopbackServerHost,
  resolveLocalServiceProxy,
} from './vite.local-auth';

describe('resolveLocalServiceProxy', () => {
  it('defaults to OIDC without requiring a service key', () => {
    expect(
      resolveLocalServiceProxy({
        command: 'build',
        proxyTarget: 'https://dev.backend.everyarrow.io',
      })
    ).toEqual({ mode: 'oidc' });
  });

  it('keeps the service key only in server-side proxy headers', () => {
    expect(
      resolveLocalServiceProxy({
        command: 'serve',
        serverAuthMode: 'local_service_key',
        browserAuthMode: 'local_service_key',
        proxyTarget: 'http://127.0.0.1:18290',
        serviceApiKey: 'ea_local_test',
      })
    ).toEqual({
      mode: 'local_service_key',
      proxyHeaders: { 'x-api-key': 'ea_local_test' },
    });
  });

  it('rejects local mode during a production build', () => {
    expect(() =>
      resolveLocalServiceProxy({
        command: 'build',
        serverAuthMode: 'local_service_key',
        browserAuthMode: 'local_service_key',
        proxyTarget: 'http://127.0.0.1:18290',
        serviceApiKey: 'ea_local_test',
      })
    ).toThrow(/development server/);
  });

  it('rejects a remote Event Manager target', () => {
    expect(() =>
      resolveLocalServiceProxy({
        command: 'serve',
        serverAuthMode: 'local_service_key',
        browserAuthMode: 'local_service_key',
        proxyTarget: 'https://backend.everyarrow.io',
        serviceApiKey: 'ea_local_test',
      })
    ).toThrow(/loopback host/);
  });

  it('rejects a missing local service key', () => {
    expect(() =>
      resolveLocalServiceProxy({
        command: 'serve',
        serverAuthMode: 'local_service_key',
        browserAuthMode: 'local_service_key',
        proxyTarget: 'http://localhost:18290',
      })
    ).toThrow(/EA_CONSOLE_LOCAL_SERVICE_API_KEY/);
  });

  it('rejects disagreement between server and browser modes', () => {
    expect(() =>
      resolveLocalServiceProxy({
        command: 'serve',
        serverAuthMode: 'oidc',
        browserAuthMode: 'local_service_key',
        proxyTarget: 'http://127.0.0.1:18290',
      })
    ).toThrow(/does not match/);
  });
});

describe('assertLoopbackServerHost', () => {
  it('accepts loopback listeners', () => {
    expect(() => assertLoopbackServerHost('127.0.0.1')).not.toThrow();
    expect(() => assertLoopbackServerHost('localhost')).not.toThrow();
  });

  it('rejects externally reachable listeners', () => {
    expect(() => assertLoopbackServerHost('0.0.0.0')).toThrow(/loopback host/);
    expect(() => assertLoopbackServerHost(true)).toThrow(/loopback host/);
  });
});
