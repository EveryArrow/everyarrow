package com.everyarrow.eventengine.internal.plugins.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.everyarrow.eventengine.core.hooks.SecurityAuthenticationException;
import com.everyarrow.eventengine.core.hooks.SecurityBearerTokenVerifier;
import com.everyarrow.utilities.environment.Environment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;

class OidcJwksBearerTokenVerifierTest {

    @AfterEach
    void resetEnvironment() {
        Environment.reset();
    }

    @Test
    void humanTokenDefaultsAuthProviderIdToSubject() {
        DecodedJWT decoded = decodeToken(Map.of(
                "sub", "user-123",
                "preferred_username", "alice",
                "azp", "everyarrow-console"
        ));

        SecurityBearerTokenVerifier.VerifiedBearerToken verified =
                OidcJwksBearerTokenVerifier.toVerifiedBearerToken(decoded, Environment.getInstance());

        assertEquals("user-123", verified.subject());
        assertEquals("user-123", verified.authProviderId());
        assertEquals("everyarrow-console", verified.clientId());
        assertEquals("alice", verified.preferredUsername());
        assertNull(verified.email());
    }

    @Test
    void keycloakServiceAccountDefaultsAuthProviderIdToAzp() {
        DecodedJWT decoded = decodeToken(Map.of(
                "sub", "service-user-uuid",
                "preferred_username", "service-account-pipeline-runner",
                "azp", "pipeline-runner"
        ));

        SecurityBearerTokenVerifier.VerifiedBearerToken verified =
                OidcJwksBearerTokenVerifier.toVerifiedBearerToken(decoded, Environment.getInstance());

        assertEquals("service-user-uuid", verified.subject());
        assertEquals("pipeline-runner", verified.authProviderId());
        assertEquals("pipeline-runner", verified.clientId());
        assertEquals("service-account-pipeline-runner", verified.preferredUsername());
        assertNull(verified.email());
    }

    @Test
    void serviceAccountClaimOverrideCanUsePreferredUsername() {
        Environment.put("EA_SECURITY_SERVICE_ACCOUNT_AUTH_PROVIDER_ID_CLAIM", "preferred_username");

        DecodedJWT decoded = decodeToken(Map.of(
                "sub", "service-user-uuid",
                "preferred_username", "service-account-pipeline-runner",
                "azp", "pipeline-runner"
        ));

        SecurityBearerTokenVerifier.VerifiedBearerToken verified =
                OidcJwksBearerTokenVerifier.toVerifiedBearerToken(decoded, Environment.getInstance());

        assertEquals("service-account-pipeline-runner", verified.authProviderId());
    }

        @Test
        void resolveIssuerConfigsSupportsMultipleSequentialPairs() {
        Environment.put("TOKEN_ISSUER", "https://keycloak.everyarrow.io/realms/uiconsole-dev");
        Environment.put("TOKEN_ISSUER_URL", "https://keycloak.everyarrow.io/realms/uiconsole-dev/protocol/openid-connect/certs");
        Environment.put("TOKEN_ISSUER_2", "https://keycloak.everyarrow.io/realms/marketing-dev");
        Environment.put("TOKEN_ISSUER_URL_2", "https://keycloak.everyarrow.io/realms/marketing-dev/protocol/openid-connect/certs");

        List<OidcJwksBearerTokenVerifier.IssuerConfig> configs =
            OidcJwksBearerTokenVerifier.resolveIssuerConfigs(Environment.getInstance());

        assertEquals(2, configs.size());
        assertEquals("https://keycloak.everyarrow.io/realms/uiconsole-dev", configs.get(0).issuer());
        assertEquals("https://keycloak.everyarrow.io/realms/marketing-dev", configs.get(1).issuer());
        }

        @Test
        void resolveIssuerConfigsCapturesAudienceConfiguration() {
        Environment.put("TOKEN_ISSUER", "https://issuer.example");
        Environment.put("TOKEN_ISSUER_URL", "https://issuer.example/certs");
        Environment.put("TOKEN_AUDIENCES", "console-api, marketing-api");

        List<OidcJwksBearerTokenVerifier.IssuerConfig> configs =
            OidcJwksBearerTokenVerifier.resolveIssuerConfigs(Environment.getInstance());

        assertEquals(List.of("console-api", "marketing-api"), configs.get(0).audiences());
        }

        @Test
        void resolveIssuerConfigSelectsMatchingIssuerFromToken() {
        Environment.put("TOKEN_ISSUER", "https://keycloak.everyarrow.io/realms/uiconsole-dev");
        Environment.put("TOKEN_ISSUER_URL", "https://keycloak.everyarrow.io/realms/uiconsole-dev/protocol/openid-connect/certs");
        Environment.put("TOKEN_ISSUER_2", "https://keycloak.everyarrow.io/realms/marketing-dev");
        Environment.put("TOKEN_ISSUER_URL_2", "https://keycloak.everyarrow.io/realms/marketing-dev/protocol/openid-connect/certs");

        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "iss", "https://keycloak.everyarrow.io/realms/marketing-dev",
            "azp", "crm"
        ));

        OidcJwksBearerTokenVerifier.IssuerConfig config =
            OidcJwksBearerTokenVerifier.resolveIssuerConfig(decoded, Environment.getInstance());

        assertEquals("https://keycloak.everyarrow.io/realms/marketing-dev", config.issuer());
        assertEquals(
            "https://keycloak.everyarrow.io/realms/marketing-dev/protocol/openid-connect/certs",
            config.jwksUrl());
        }

        @Test
        void resolveIssuerConfigRejectsUnsupportedIssuer() {
        Environment.put("TOKEN_ISSUER", "https://keycloak.everyarrow.io/realms/uiconsole-dev");
        Environment.put("TOKEN_ISSUER_URL", "https://keycloak.everyarrow.io/realms/uiconsole-dev/protocol/openid-connect/certs");
        Environment.put("TOKEN_ISSUER_2", "https://keycloak.everyarrow.io/realms/marketing-dev");
        Environment.put("TOKEN_ISSUER_URL_2", "https://keycloak.everyarrow.io/realms/marketing-dev/protocol/openid-connect/certs");

        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "iss", "https://keycloak.everyarrow.io/realms/other-dev",
            "azp", "crm"
        ));

        SecurityAuthenticationException exception = assertThrows(
            SecurityAuthenticationException.class,
            () -> OidcJwksBearerTokenVerifier.resolveIssuerConfig(decoded, Environment.getInstance()));

        assertEquals(
            "Unsupported bearer token issuer: https://keycloak.everyarrow.io/realms/other-dev",
            exception.getMessage());
        }

        @Test
        void validateAudienceAcceptsConfiguredAudience() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "aud", "console-api"
        ));
        OidcJwksBearerTokenVerifier.IssuerConfig config =
            new OidcJwksBearerTokenVerifier.IssuerConfig(
                "https://issuer.example",
                "https://issuer.example/certs",
                List.of("console-api"));

        OidcJwksBearerTokenVerifier.validateAudience(decoded, config);
        }

        @Test
        void validateAudienceRejectsMissingConfiguredAudience() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "aud", "console-api"
        ));
        OidcJwksBearerTokenVerifier.IssuerConfig config =
            new OidcJwksBearerTokenVerifier.IssuerConfig(
                "https://issuer.example",
                "https://issuer.example/certs",
                List.of());

        SecurityAuthenticationException exception = assertThrows(
            SecurityAuthenticationException.class,
            () -> OidcJwksBearerTokenVerifier.validateAudience(decoded, config));

        assertEquals("Missing TOKEN_AUDIENCE configuration for issuer: https://issuer.example",
            exception.getMessage());
        }

        @Test
    void validateAudienceRejectsWrongAudience() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "aud", "other-api"
        ));
        OidcJwksBearerTokenVerifier.IssuerConfig config =
            new OidcJwksBearerTokenVerifier.IssuerConfig(
                "https://issuer.example",
                "https://issuer.example/certs",
                List.of("console-api"));

        SecurityAuthenticationException exception = assertThrows(
            SecurityAuthenticationException.class,
            () -> OidcJwksBearerTokenVerifier.validateAudience(decoded, config));

        assertEquals("Unsupported bearer token audience", exception.getMessage());
        }

        @Test
        void validateAudienceAcceptsAzpWhenAudienceClaimDoesNotMatch() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "aud", "account",
            "azp", "everyarrow-app"
        ));
        OidcJwksBearerTokenVerifier.IssuerConfig config =
            new OidcJwksBearerTokenVerifier.IssuerConfig(
                "https://issuer.example",
                "https://issuer.example/certs",
                List.of("everyarrow-app"));

        OidcJwksBearerTokenVerifier.validateAudience(decoded, config);
        }

        @Test
        void validateAudienceAcceptsClientIdWhenAudienceClaimIsMissing() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "client_id", "everyarrow-app"
        ));
        OidcJwksBearerTokenVerifier.IssuerConfig config =
            new OidcJwksBearerTokenVerifier.IssuerConfig(
                "https://issuer.example",
                "https://issuer.example/certs",
                List.of("everyarrow-app"));

        OidcJwksBearerTokenVerifier.validateAudience(decoded, config);
        }

        @Test
        void humanTokenCapturesEmailClaim() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "preferred_username", "alice",
            "email", "alice@example.com",
            "azp", "everyarrow-console"
        ));

        SecurityBearerTokenVerifier.VerifiedBearerToken verified =
            OidcJwksBearerTokenVerifier.toVerifiedBearerToken(decoded, Environment.getInstance());

        assertEquals("alice@example.com", verified.email());
    }

    @Test
    void humanTokenFallsBackToEmailShapedPreferredUsername() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "preferred_username", "alice@example.com",
            "azp", "crm"
        ));

        SecurityBearerTokenVerifier.VerifiedBearerToken verified =
            OidcJwksBearerTokenVerifier.toVerifiedBearerToken(decoded, Environment.getInstance());

        assertEquals("alice@example.com", verified.email());
    }

    @Test
    void humanTokenDoesNotTreatNonEmailPreferredUsernameAsEmail() {
        DecodedJWT decoded = decodeToken(Map.of(
            "sub", "user-123",
            "preferred_username", "alice",
            "azp", "crm"
        ));

        SecurityBearerTokenVerifier.VerifiedBearerToken verified =
            OidcJwksBearerTokenVerifier.toVerifiedBearerToken(decoded, Environment.getInstance());

        assertNull(verified.email());
    }

    private static DecodedJWT decodeToken(Map<String, String> claims) {
        Map<String, String> payload = new LinkedHashMap<>(claims);

        String headerJson = "{\"alg\":\"none\",\"typ\":\"JWT\"}";
        StringBuilder payloadJson = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : payload.entrySet()) {
            if (!first) {
                payloadJson.append(',');
            }
            first = false;
            payloadJson.append('"').append(entry.getKey()).append('"')
                    .append(':')
                    .append('"').append(entry.getValue()).append('"');
        }
        payloadJson.append('}');

        String token = base64Url(headerJson) + "." + base64Url(payloadJson.toString()) + ".";
        return JWT.decode(token);
    }

    private static String base64Url(String value) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
