package com.everyarrow.eventengine.internal.plugins.security;

/**
 * Legacy type retained for private binary/source compatibility.
 *
 * @deprecated Auth0 is not an active provider. Use the provider-neutral OIDC/JWKS verifier.
 */
@Deprecated(forRemoval = false)
public class Auth0JwksBearerTokenVerifier extends OidcJwksBearerTokenVerifier {
}
