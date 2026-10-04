package com.everyarrow.eventengine.internal.plugins.security;

import com.auth0.jwk.Jwk;
import com.auth0.jwk.JwkProvider;
import com.auth0.jwk.JwkProviderBuilder;
import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.Claim;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.everyarrow.eventengine.core.hooks.SecurityAuthenticationException;
import com.everyarrow.eventengine.core.hooks.SecurityBearerTokenVerifier;
import com.everyarrow.utilities.environment.Environment;

import java.net.URI;
import java.net.MalformedURLException;
import java.net.URL;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class OidcJwksBearerTokenVerifier implements SecurityBearerTokenVerifier {

    private final Map<String, JwkProvider> jwkProviders = new ConcurrentHashMap<>();

    @Override
    public VerifiedBearerToken verify(String token) {
        if (token == null || token.isBlank()) {
            throw new SecurityAuthenticationException("Missing bearer token");
        }

        try {
            Environment environment = Environment.getInstance();
            DecodedJWT decoded = JWT.decode(token);
            String keyId = decoded.getKeyId();
            if (keyId == null || keyId.isBlank()) {
                throw new SecurityAuthenticationException("Bearer token missing key id");
            }

            IssuerConfig issuerConfig = resolveIssuerConfig(decoded, environment);
            validateAudience(decoded, issuerConfig);

            Jwk jwk = getJwkProvider(issuerConfig.jwksUrl()).get(keyId);
            Algorithm algorithm = Algorithm.RSA256((RSAPublicKey) jwk.getPublicKey(), null);
            JWTVerifier verifier = JWT.require(algorithm)
                    .withIssuer(issuerConfig.issuer())
                    .build();

            DecodedJWT verified = verifier.verify(token);
            validateAudience(verified, issuerConfig);
            return toVerifiedBearerToken(verified, environment);
        } catch (SecurityAuthenticationException ex) {
            throw ex;
        } catch (Exception ex) {
            String detail = ex.getMessage();
            if (detail == null || detail.isBlank()) {
                throw new SecurityAuthenticationException("Bearer token verification failed", ex);
            }
            throw new SecurityAuthenticationException("Bearer token verification failed: " + detail, ex);
        }
    }

    private JwkProvider getJwkProvider(String jwksUrl) {
        return jwkProviders.computeIfAbsent(jwksUrl, url -> new JwkProviderBuilder(toUrl(url))
                .cached(10, 24, TimeUnit.HOURS)
                .rateLimited(10, 1, TimeUnit.MINUTES)
                .build());
    }

    static IssuerConfig resolveIssuerConfig(DecodedJWT decoded, Environment environment) {
        List<IssuerConfig> configs = resolveIssuerConfigs(environment);
        if (configs.isEmpty()) {
            throw new SecurityAuthenticationException("Missing TOKEN_ISSUER/TOKEN_ISSUER_URL configuration");
        }

        String tokenIssuer = decoded == null ? null : decoded.getIssuer();
        if (tokenIssuer == null || tokenIssuer.isBlank()) {
            throw new SecurityAuthenticationException("Bearer token missing issuer");
        }

        for (IssuerConfig config : configs) {
            if (config.issuer().equals(tokenIssuer)) {
                return config;
            }
        }

        throw new SecurityAuthenticationException("Unsupported bearer token issuer: " + tokenIssuer);
    }

    static List<IssuerConfig> resolveIssuerConfigs(Environment environment) {
        List<IssuerConfig> configs = new ArrayList<>();

        for (int index = 1; index < 100; index++) {
            String suffix = index == 1 ? "" : "_" + index;
            String issuerKey = "TOKEN_ISSUER" + suffix;
            String jwksKey = "TOKEN_ISSUER_URL" + suffix;
            String audienceKey = "TOKEN_AUDIENCE" + suffix;
            String audiencesKey = "TOKEN_AUDIENCES" + suffix;
            String issuer = environment.get(issuerKey);
            String jwksUrl = environment.get(jwksKey);
            List<String> audiences = resolveAudiences(
                    environment.get(audienceKey),
                    environment.get(audiencesKey));

            boolean missingIssuer = issuer == null || issuer.isBlank();
            boolean missingJwks = jwksUrl == null || jwksUrl.isBlank();
            if (missingIssuer && missingJwks) {
                if (index == 1) {
                    continue;
                }
                break;
            }

            if (missingIssuer || missingJwks) {
                throw new SecurityAuthenticationException(
                        "Incomplete token issuer configuration for suffix '" + suffix + "'");
            }

            String resolvedIssuer = issuer == null ? null : issuer.trim();
            String resolvedJwksUrl = jwksUrl == null ? null : jwksUrl.trim();
            configs.add(new IssuerConfig(resolvedIssuer, resolvedJwksUrl, audiences));
        }

        return configs;
    }

    static void validateAudience(DecodedJWT decoded, IssuerConfig config) {
        if (config == null || config.audiences() == null || config.audiences().isEmpty()) {
            throw new SecurityAuthenticationException("Missing TOKEN_AUDIENCE configuration for issuer: "
                    + (config == null ? "unknown" : config.issuer()));
        }

        boolean matched = false;
        List<String> tokenAudiences = decoded == null ? null : decoded.getAudience();
        if (tokenAudiences != null && !tokenAudiences.isEmpty()) {
            matched = tokenAudiences.stream().anyMatch(config.audiences()::contains);
        }
        if (!matched) {
            String clientAudience = firstNonBlank(
                    claimAsString(decoded, "azp"),
                    claimAsString(decoded, "client_id"),
                    claimAsString(decoded, "clientId"));
            matched = clientAudience != null && config.audiences().contains(clientAudience);
        }
        if (!matched) {
            throw new SecurityAuthenticationException("Unsupported bearer token audience");
        }
    }

    private static List<String> resolveAudiences(String audience, String audiences) {
        List<String> resolved = new ArrayList<>();
        addAudienceValues(resolved, audience);
        addAudienceValues(resolved, audiences);
        return List.copyOf(resolved);
    }

    private static void addAudienceValues(List<String> resolved, String configured) {
        if (configured == null || configured.isBlank()) {
            return;
        }

        for (String value : configured.split(",")) {
            String trimmed = value.trim();
            if (!trimmed.isEmpty() && !resolved.contains(trimmed)) {
                resolved.add(trimmed);
            }
        }
    }

    record IssuerConfig(String issuer, String jwksUrl, List<String> audiences) {}

    static VerifiedBearerToken toVerifiedBearerToken(DecodedJWT verified, Environment environment) {
        String subject = verified == null ? null : verified.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new SecurityAuthenticationException("Bearer token missing subject");
        }

        String preferredUsername = claimAsString(verified, "preferred_username");
        String email = firstNonBlank(
            claimAsString(verified, "email"),
            emailLikeValue(preferredUsername));
        String clientId = firstNonBlank(
                claimAsString(verified, "clientId"),
                claimAsString(verified, "client_id"),
                claimAsString(verified, "azp"));

        String authProviderId = resolveAuthProviderId(verified, environment, subject, clientId, preferredUsername);
        return new VerifiedBearerToken(subject, authProviderId, clientId, preferredUsername, email);
    }

    static String resolveAuthProviderId(DecodedJWT verified,
                                        Environment environment,
                                        String subject,
                                        String clientId,
                                        String preferredUsername) {
        String globalClaim = environment == null ? null
                : environment.get("EA_SECURITY_AUTH_PROVIDER_ID_CLAIM", "");
        String serviceAccountClaim = environment == null ? null
                : environment.get("EA_SECURITY_SERVICE_ACCOUNT_AUTH_PROVIDER_ID_CLAIM", "");

        if (isServiceAccountToken(preferredUsername)) {
            return firstNonBlank(
                    claimAsString(verified, serviceAccountClaim),
                    claimAsString(verified, globalClaim),
                    claimAsString(verified, "azp"),
                    clientId,
                    preferredUsername,
                    subject);
        }

        return firstNonBlank(
                claimAsString(verified, globalClaim),
                subject);
    }

    static boolean isServiceAccountToken(String preferredUsername) {
        return preferredUsername != null && preferredUsername.startsWith("service-account-");
    }

    private static String claimAsString(DecodedJWT verified, String claimName) {
        if (verified == null || claimName == null || claimName.isBlank()) {
            return null;
        }

        Claim claim = verified.getClaim(claimName);
        if (claim == null || claim.isNull()) {
            return null;
        }

        try {
            String value = claim.asString();
            return value == null || value.isBlank() ? null : value;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }

        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }

        return null;
    }

    private static String emailLikeValue(String value) {
        if (value == null || value.isBlank() || !value.contains("@")) {
            return null;
        }

        return value;
    }

    private URL toUrl(String jwksUrl) {
        try {
            return URI.create(jwksUrl).toURL();
        } catch (IllegalArgumentException | MalformedURLException ex) {
            throw new SecurityAuthenticationException("Invalid TOKEN_ISSUER_URL", ex);
        }
    }
}
