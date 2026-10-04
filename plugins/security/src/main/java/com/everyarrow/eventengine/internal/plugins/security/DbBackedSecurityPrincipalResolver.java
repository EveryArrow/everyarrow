package com.everyarrow.eventengine.internal.plugins.security;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.hooks.SecurityPrincipalResolver;
import com.everyarrow.eventengine.core.security.SecurityDecisionCache;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.PostgresHelper;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.utilities.security.HashUtils;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.logging.Logger;

public class DbBackedSecurityPrincipalResolver implements SecurityPrincipalResolver {
    private static final Logger LOG = Logger.getLogger(DbBackedSecurityPrincipalResolver.class.getName());
    private static final String SECURITY_DB = "EveryArrow";
    private static final String SECURITY_SCHEMA = "app_security";
    private static final String RESOLVE_PRINCIPAL_FUNCTION = "resolve_principal";

    private final Engine engine;
    private final SecurityDecisionCache cache;
    private final PostgresHelper postgresHelper = new PostgresHelper();

    public DbBackedSecurityPrincipalResolver() {
        this(null, null);
    }

    public DbBackedSecurityPrincipalResolver(Engine engine) {
        this(engine, null);
    }

    public DbBackedSecurityPrincipalResolver(Engine engine, SecurityDecisionCache cache) {
        this.engine = engine;
        this.cache = cache;
    }

    @Override
    public ResolvedPrincipal resolveByAuthProviderId(String authProviderId) {
        if (authProviderId == null || authProviderId.isBlank()) {
            return new ResolvedPrincipal(null, null, null);
        }

        JsonObject params = new JsonObject();
        params.addProperty("auth_provider_id", authProviderId);
        return resolve("auth_provider_id:" + authProviderId.trim(), params);
    }

    @Override
    public ResolvedPrincipal resolveByEmail(String email) {
        if (email == null || email.isBlank()) {
            return new ResolvedPrincipal(null, null, null);
        }

        JsonObject params = new JsonObject();
        params.addProperty("email", email);
        return resolve("email:" + email.trim().toLowerCase(java.util.Locale.ROOT), params);
    }

    @Override
    public ResolvedPrincipal resolveByApiKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return new ResolvedPrincipal(null, null, null);
        }

        JsonObject params = new JsonObject();
        String keyHash = HashUtils.sha256(apiKey);
        params.addProperty("key_hash", keyHash);
        // Expiring credentials must be checked against the database on every request.
        return resolveFromBackend(params);
    }

    private ResolvedPrincipal resolve(String cacheKey, JsonObject params) {
        if (cache != null) {
            return cache.resolvePrincipal(cacheKey, () -> resolveFromBackend(params));
        }
        return resolveFromBackend(params);
    }

    private ResolvedPrincipal resolveFromBackend(JsonObject params) {
        try {
            JsonObject result = executeSecurityOrEmpty(SecurityServiceContract.RESOLVE_PRINCIPAL, params.deepCopy());
            if (!hasResolvedPrincipal(result)) {
                result = executeSecurityFallback(params.deepCopy());
            }
            JsonObject resultForLog = result;
            LOG.fine(() -> "[security] resolve_principal result resolved=" + hasResolvedPrincipal(resultForLog));
            return new ResolvedPrincipal(
                    stringValue(result, "principal_id"),
                    stringValue(result, "client_id"),
                    stringValue(result, "customer_id"),
                    stringValue(result, "customer_principal_id"));
        } catch (Exception ex) {
            LOG.warning(() -> "[security] resolve_principal failed error=" + ex.getClass().getSimpleName()
                    + ": " + safeMessage(ex));
            return new ResolvedPrincipal(null, null, null);
        }
    }

    private JsonObject executeSecurityOrEmpty(String serviceType, JsonObject params) {
        try {
            return executeSecurity(serviceType, params);
        } catch (Exception ex) {
            LOG.fine(() -> "[security] registry resolve_principal unavailable, falling back to DB: "
                    + ex.getClass().getSimpleName());
            return new JsonObject();
        }
    }

    private JsonObject executeSecurity(String serviceType, JsonObject params) throws Exception {
        if (engine == null) {
            throw new IllegalStateException("Engine is required for security registry calls");
        }

        ServiceCall call = new ServiceCall(engine);
        call.setType(serviceType);
        call.setParams(params);
        call.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        call.putMetadata(InternalCallMetadata.PERCH_LIFECYCLE_CALL, true);
        JsonElement result = engine.execute(call).getBody();
        if (result == null || result.isJsonNull() || !result.isJsonObject()) {
            return new JsonObject();
        }

        return result.getAsJsonObject();
    }

    private JsonObject executeSecurityFallback(JsonObject params) {
        return postgresHelper.processDbFunction(
                SECURITY_DB,
                SECURITY_SCHEMA,
                RESOLVE_PRINCIPAL_FUNCTION,
                params);
    }

    private boolean hasResolvedPrincipal(JsonObject result) {
        return stringValue(result, "principal_id") != null;
    }

    private String safeMessage(Exception ex) {
        if (ex == null || ex.getMessage() == null || ex.getMessage().isBlank()) {
            return "<blank>";
        }
        return ex.getMessage();
    }

    private String stringValue(JsonObject json, String key) {
        if (json == null || key == null || !json.has(key)) {
            return null;
        }

        JsonElement value = json.get(key);
        if (value == null || value.isJsonNull()) {
            return null;
        }

        try {
            String asString = value.getAsString();
            return asString == null || asString.isBlank() ? null : asString;
        } catch (Exception ignored) {
            return null;
        }
    }
}
