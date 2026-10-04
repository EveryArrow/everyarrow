import { describe, expect, it } from 'vitest';
import { resolveConsoleRouteAccess } from './consoleRouteAuthorization';

describe('database-authorized Console routes', () => {
  it('allows a route returned in the authorized composition', () => {
    expect(
      resolveConsoleRouteAccess({
        isRoot: false,
        isRegisteredRoute: true,
        zoneObject: {
          authorization_audit: {
            mode: 'enforced',
            enforced: true,
            allowed: true,
            required_count: 1,
          },
        },
      })
    ).toBe('allowed');
  });

  it('denies a registered route omitted from the authorized composition', () => {
    expect(
      resolveConsoleRouteAccess({
        isRoot: false,
        isRegisteredRoute: true,
        zoneObject: null,
      })
    ).toBe('forbidden');
  });

  it('denies an explicitly rejected database item', () => {
    expect(
      resolveConsoleRouteAccess({
        isRoot: false,
        isRegisteredRoute: true,
        zoneObject: {
          authorization_audit: {
            mode: 'enforced',
            enforced: true,
            allowed: false,
            required_count: 1,
          },
        },
      })
    ).toBe('forbidden');
  });

  it('keeps unknown routes distinct from denied routes', () => {
    expect(
      resolveConsoleRouteAccess({
        isRoot: false,
        isRegisteredRoute: false,
        zoneObject: null,
      })
    ).toBe('not-found');
  });

  it('rejects direct access to internal-only metadata on the public console', () => {
    expect(
      resolveConsoleRouteAccess({
        isRoot: false,
        isRegisteredRoute: true,
        zoneObject: { surfaces: ['everyarrow-internal'] },
      })
    ).toBe('forbidden');
  });
});
