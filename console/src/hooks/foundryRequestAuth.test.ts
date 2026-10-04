import { describe, expect, it } from 'vitest';
import {
  foundryAuthorizationHeaders,
  foundryPrincipalResolutionParams,
} from './foundryRequestAuth';

describe('Foundry request authentication', () => {
  it('uses the authenticated service principal in local proxy mode', () => {
    expect(foundryPrincipalResolutionParams(undefined, true)).toEqual({});
    expect(foundryAuthorizationHeaders(true, undefined)).toBeUndefined();
  });

  it('preserves OIDC identity hints and bearer headers', () => {
    expect(
      foundryPrincipalResolutionParams(
        { sub: 'provider-subject', email: 'owner@example.com' },
        false
      )
    ).toEqual({
      auth_provider_id: 'provider-subject',
      email: 'owner@example.com',
    });
    expect(foundryAuthorizationHeaders(false, 'token')).toEqual({
      Authorization: 'Bearer token',
      'X-EveryArrow-Authorization': 'Bearer token',
    });
  });

  it('keeps OIDC fail-closed without authenticated browser state', () => {
    expect(() => foundryPrincipalResolutionParams(undefined, false)).toThrow(
      /authenticated API Builder customer/
    );
    expect(() => foundryAuthorizationHeaders(false, undefined)).toThrow(
      /authentication token is missing/
    );
  });
});
