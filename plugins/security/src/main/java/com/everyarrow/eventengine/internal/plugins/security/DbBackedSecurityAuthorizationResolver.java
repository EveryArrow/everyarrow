package com.everyarrow.eventengine.internal.plugins.security;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAuthorizationResolver;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.security.SecurityDecisionCache;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.PostgresHelper;
import com.everyarrow.utilities.security.HashUtils;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.lang.reflect.Method;
import java.util.logging.Logger;

public class DbBackedSecurityAuthorizationResolver implements SecurityAuthorizationResolver {
    private static final Logger LOG = Logger.getLogger(DbBackedSecurityAuthorizationResolver.class.getName());
    private static final Method TARGET_PROJECT_ID_ACCESSOR = resolveTargetProjectIdAccessor();
    private static final String SECURITY_DB = "EveryArrow";
    private static final String SECURITY_SCHEMA = "app_security";
    private static final String AUTHORIZE_SERVICE_CALL_FUNCTION = "authorize_service_call";

    private final Engine engine;
    private final SecurityDecisionCache cache;
    private final PostgresHelper postgresHelper = new PostgresHelper();

    public DbBackedSecurityAuthorizationResolver() {
        this(null, null);
    }

    public DbBackedSecurityAuthorizationResolver(Engine engine) {
        this(engine, null);
    }

    public DbBackedSecurityAuthorizationResolver(Engine engine, SecurityDecisionCache cache) {
        this.engine = engine;
        this.cache = cache;
    }

    @Override
    public boolean isAuthorized(AuthorizationRequest request) {
        return authorize(request).authorized();
    }

    @Override
    public AuthorizationResult authorize(AuthorizationRequest request) {
        if (request == null) {
            return new AuthorizationResult(false, false, null, null, null, null, false);
        }

        // Positive API-key decisions cannot outlive a credential's database expiry.
        if (cache != null && request.credentialType() != SecurityContext.CredentialType.API_KEY) {
            return cache.authorize(cacheKey(request), () -> authorizeFromBackend(request));
        }
        return authorizeFromBackend(request);
    }

    private AuthorizationResult authorizeFromBackend(AuthorizationRequest request) {
        try {
            JsonObject result = executeSecurityOrEmpty(SecurityServiceContract.AUTHORIZE_SERVICE_CALL, authorizationEnvelope(request));
            if (!hasAuthorizationDecision(result)) {
                result = executeSecurityFallback(authorizationEnvelope(request));
            }
            AuthorizationResult decision = authorizationResult(result);
            if (!decision.authorized()) {
                String status = stringValue(result, "status");
                String reason = stringValue(result, "reason");
                LOG.warning(() -> "[security] authorization denied"
                        + " serviceType=" + safe(request.serviceType())
                        + " credentialType=" + safe(request.credentialType() == null
                                ? null
                                : request.credentialType().name())
                        + " authenticated=" + decision.authenticated()
                        + " status=" + safe(status)
                        + " reason=" + safe(reason));
            }
            return decision;
        } catch (Exception ignored) {
            LOG.warning(() -> "[security] authorization failed"
                    + " serviceType=" + safe(request.serviceType())
                    + " error=" + ignored.getClass().getSimpleName());
            return new AuthorizationResult(false, false, null, null, null, null, false);
        }
    }

    private JsonObject executeSecurityOrEmpty(String serviceType, JsonObject params) {
        try {
            return executeSecurity(serviceType, params);
        } catch (Exception ignored) {
            return new JsonObject();
        }
    }

    private String cacheKey(AuthorizationRequest request) {
        return String.join("|",
                safe(request.credentialType() == null ? null : request.credentialType().name()),
                safe(request.authProviderId()),
                safeLower(request.email()),
                safeApiKeyHash(request),
                safe(request.serviceType()),
                safe(request.securedItem()),
                safe(request.securedObjectTypeName()),
                safe(request.targetConsoleId()),
                safe(request.customerIdHint()),
                safe(targetProjectId(request)));
    }

    private JsonObject authorizationEnvelope(AuthorizationRequest request) {
        JsonObject params = new JsonObject();
        params.addProperty("service_type", request.serviceType());
        params.addProperty("secured_item", request.securedItem());
        params.addProperty("secured_object_type_name", request.securedObjectTypeName());
        if (request.targetConsoleId() != null && !request.targetConsoleId().isBlank()) {
            params.addProperty("console_id", request.targetConsoleId());
        }
        if (request.customerIdHint() != null && !request.customerIdHint().isBlank()) {
            params.addProperty("customer_id_hint", request.customerIdHint());
        }
        String targetProjectId = targetProjectId(request);
        if (targetProjectId != null && !targetProjectId.isBlank()) {
            params.addProperty("project_id", targetProjectId);
        }

        JsonObject credential = new JsonObject();
        if (request.credentialType() == SecurityContext.CredentialType.API_KEY) {
            if (request.apiKey() == null || request.apiKey().isBlank()) {
                credential.addProperty("credential_kind", "api_key");
                params.add("credential", credential);
                return params;
            }
            credential.addProperty("credential_kind", "api_key");
            credential.addProperty("key_hash", HashUtils.sha256(request.apiKey()));
        } else if (request.credentialType() == SecurityContext.CredentialType.BEARER) {
            credential.addProperty("credential_kind", "ux_session");
            if (request.authProviderId() != null && !request.authProviderId().isBlank()) {
                credential.addProperty("auth_provider_id", request.authProviderId());
            }
            if (request.email() != null && !request.email().isBlank()) {
                credential.addProperty("email", request.email());
            }
        } else {
            credential.addProperty("credential_kind", "none");
        }

        params.add("credential", credential);
        return params;
    }

    private boolean booleanValue(JsonObject json, String key) {
        if (json == null || key == null || !json.has(key)) {
            return false;
        }

        JsonElement value = json.get(key);
        if (value == null || value.isJsonNull()) {
            return false;
        }

        try {
            return value.getAsBoolean();
        } catch (Exception ignored) {
            return false;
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
                AUTHORIZE_SERVICE_CALL_FUNCTION,
                params);
    }

    private boolean hasAuthorizationDecision(JsonObject json) {
        return hasValue(json, "authorized") || hasValue(json, "value");
    }

    private AuthorizationResult authorizationResult(JsonObject json) {
        boolean authorized = hasValue(json, "authorized")
                ? booleanValue(json, "authorized")
                : booleanValue(json, "value");
        boolean authenticated = hasValue(json, "authenticated")
                ? booleanValue(json, "authenticated")
                : authorized;
        return new AuthorizationResult(
                authorized,
                authenticated,
                stringValue(json, "principal_id"),
                stringValue(json, "client_id"),
                stringValue(json, "customer_id"),
                stringValue(json, "customer_principal_id"),
                stringValue(json, "console_id"),
                booleanValue(json, "everyarrow_admin"));
    }

    private boolean hasValue(JsonObject json, String key) {
        return json != null && key != null && json.has(key) && !json.get(key).isJsonNull();
    }

    private String stringValue(JsonObject json, String key) {
        if (!hasValue(json, key)) {
            return null;
        }

        try {
            String value = json.get(key).getAsString();
            return value == null || value.isBlank() ? null : value;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String safeApiKeyHash(AuthorizationRequest request) {
        if (request == null || request.apiKey() == null || request.apiKey().isBlank()) {
            return "";
        }
        return HashUtils.sha256(request.apiKey());
    }

    private static Method resolveTargetProjectIdAccessor() {
        try {
            return AuthorizationRequest.class.getMethod("targetProjectId");
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private String targetProjectId(AuthorizationRequest request) {
        if (request == null || TARGET_PROJECT_ID_ACCESSOR == null) {
            return null;
        }

        try {
            Object value = TARGET_PROJECT_ID_ACCESSOR.invoke(request);
            return value instanceof String projectId && !projectId.isBlank()
                    ? projectId
                    : null;
        } catch (ReflectiveOperationException exception) {
            LOG.warning(() -> "[security] could not read optional Event Manager project scope"
                    + " error=" + exception.getClass().getSimpleName());
            return null;
        }
    }

    private String safeLower(String value) {
        return value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
