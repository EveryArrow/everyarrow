import { describe, expect, it } from 'vitest';

import { resolveRuntimeConfigValue } from './runtimeConfig';

describe('runtime config resolution', () => {
  it('prefers an explicit development backend over the checked-in runtime default', () => {
    expect(
      resolveRuntimeConfigValue(
        'VITE_BACKEND_SERVICES_URI',
        { VITE_BACKEND_SERVICES_URI: 'https://dev.backend.everyarrow.io' },
        { VITE_BACKEND_SERVICES_URI: 'http://127.0.0.1:8080' },
        true
      )
    ).toBe('http://127.0.0.1:8080');
  });

  it('keeps the runtime value outside development mode', () => {
    expect(
      resolveRuntimeConfigValue(
        'VITE_SOCKET_URI',
        { VITE_SOCKET_URI: 'https://backend.everyarrow.io' },
        { VITE_SOCKET_URI: 'http://127.0.0.1:8080' },
        false
      )
    ).toBe('https://backend.everyarrow.io');
  });
});
