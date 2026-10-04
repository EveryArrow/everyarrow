package com.everyarrow.eventengine.core.services.installation;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.annotations.*;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.installation.*;
import com.google.gson.*;

/** Transport adapter; authorization state and lifecycle behavior live in the shared product client. */
public final class InstallationAuthorizationHandler implements ServiceCallHandler {
    private final InstallationAuthorization authorization;
    private final InstallationLifecycleClient client;
    public InstallationAuthorizationHandler() { this(InstallationAuthorization.fromEnvironment(key -> com.everyarrow.utilities.environment.Environment.getInstance().get(key, null))); }
    public InstallationAuthorizationHandler(InstallationAuthorization authorization) {
        this.authorization = java.util.Objects.requireNonNull(authorization); this.client = new InstallationLifecycleClient(authorization);
    }
    @ServiceCallName(value="event_manager.api.installation_status", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/status", method="GET", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_credits:read"})
    public JsonElement status(ServiceCall call) { return authorization.status(); }

    @ServiceCallName(value="event_manager.api.installation_request", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/request", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement request(ServiceCall call) {
        return authorization.prepare(action(call), call.getParams().has("approvalId") ? text(call, "approvalId") : null);
    }

    @ServiceCallName(value="event_manager.api.installation_import", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/import", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement importAuthorization(ServiceCall call) { return authorization.importToken(text(call, "authorizationToken")); }

    @ServiceCallName(value="event_manager.api.installation_lifecycle", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/lifecycle", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement lifecycle(ServiceCall call) { return client.execute(action(call), call.getParams().getAsJsonObject("accountProof")); }

    @ServiceCallName(value="event_manager.api.installation_registration_start", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/registration/start", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement registrationStart(ServiceCall call) { return client.registrationStart(call.getParams()); }

    @ServiceCallName(value="event_manager.api.installation_registration_verify", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/registration/verify", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement registrationVerify(ServiceCall call) { return client.registrationVerify(call.getParams()); }

    @ServiceCallName(value="event_manager.api.installation_recovery_start", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/recovery/start", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement recoveryStart(ServiceCall call) { return client.recoveryStart(call.getParams()); }

    @ServiceCallName(value="event_manager.api.installation_recovery_verify", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/recovery/verify", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement recoveryVerify(ServiceCall call) { return client.recoveryVerify(call.getParams()); }

    @ServiceCallName(value="event_manager.api.installation_deactivate", applicationKey="EVENT_MANAGER")
    @RestRoute(path="/installation/deactivate", method="POST", applicationKey="EVENT_MANAGER")
    @Secured(roles={"system","admin"}, scopes={"execution_licenses:write"})
    public JsonElement deactivate(ServiceCall call) { return authorization.deactivate(); }

    private static LifecycleAction action(ServiceCall call) { return LifecycleAction.valueOf(text(call, "action")); }
    private static String text(ServiceCall call, String key) {
        JsonElement value = call.getParams().get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new AuthorizationException("INVALID_INSTALLATION_INPUT");
        return value.getAsString();
    }
    @Override public JsonElement execute(JsonObject params, String type, String source) { throw new AuthorizationException("NAMED_INSTALLATION_SERVICE_REQUIRED"); }
}
