package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.security.SecurityApplicationTargets;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Set;

/** Read-only composition over Console, the runtime registry and SAFE. */
public final class SecuredObjectsService {
    private static final Gson GSON = new Gson();
    private static final String SQL = resource("/security/secured-objects.sql");
    private static final Set<String> SELF_RESOLUTION = Set.of(SecurityServiceContract.CHECK_API_KEY_ACCESS,
            SecurityServiceContract.RESOLVE_CUSTOMER_SCOPE, SecurityServiceContract.RESOLVE_PRINCIPAL);
    private final Engine engine;

    public SecuredObjectsService(Engine engine) { this.engine = engine; }

    public JsonObject list(SecurityContext actor, JsonObject input) throws SQLException {
        requireActor(actor);
        SecuredObjectsRequest request = SecuredObjectsRequest.parse(input);
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            String customerId = authorize(connection, actor, request);
            JsonObject params = GSON.toJsonTree(request).getAsJsonObject();
            params.addProperty("customerId", customerId);
            params.add("runtime", runtimePolicies());
            try (var query = connection.prepareStatement(SQL)) {
                query.setQueryTimeout(10);
                query.setString(1, params.toString());
                try (var result = query.executeQuery()) {
                    if (!result.next()) throw new SQLException("Inventory response missing");
                    JsonObject response = JsonParser.parseString(result.getString(1)).getAsJsonObject();
                    connection.commit();
                    return response;
                }
            }
        }
    }

    static void requireActor(SecurityContext actor) {
        if (actor == null || !actor.isAuthenticated() || actor.getPrincipalId() == null) {
            throw new SecurityAccessDeniedException("Security inventory access denied");
        }
    }

    static String authorize(Connection connection, SecurityContext actor, SecuredObjectsRequest request) throws SQLException {
        requireActor(actor);
        // Reload active identity; neither request.customer_id nor a stale context determines the tenant.
        try (var query = connection.prepareStatement("SELECT * FROM platform_runtime.security_inventory_scope(?::text,?::text,?::text,?::text)")) {
            query.setQueryTimeout(5);
            query.setString(1, SecuredObjectsRequest.uuid(actor.getPrincipalId()));
            query.setString(2, request.consoleId());
            query.setString(3, request.projectId()); query.setString(4, request.projectId());
            String customer;
            try (var result = query.executeQuery()) {
                if (!result.next()) throw new SecurityAccessDeniedException("Security inventory access denied");
                customer = result.getString(1);
            }
            for (String capability : new String[]{"everyarrow-platform.nav.security.applications", "everyarrow-platform.nav.security.roles"}) {
                JsonObject identity = new JsonObject();
                identity.addProperty("service_type", capability);
                identity.addProperty("secured_item", capability);
                identity.addProperty("customer_id_hint", customer);
                identity.addProperty("console_id", request.consoleId());
                identity.addProperty("project_id", request.projectId());
                JsonObject credential = new JsonObject();
                credential.addProperty("principal_id", actor.getPrincipalId());
                identity.add("credential", credential);
                try (var policy = connection.prepareStatement("SELECT app_security.authorize_service_call(?::json)")) {
                    policy.setQueryTimeout(5); policy.setString(1, identity.toString());
                    try (var result = policy.executeQuery()) {
                        if (!result.next() || !authorized(JsonParser.parseString(result.getString(1)))) {
                            throw new SecurityAccessDeniedException("Security inventory access denied");
                        }
                    }
                }
            }
            return customer;
        }
    }

    static boolean authorized(JsonElement result) {
        if (result == null || !result.isJsonObject()) return false;
        JsonElement allowed = result.getAsJsonObject().get("authorized");
        return allowed != null && allowed.isJsonPrimitive() && allowed.getAsJsonPrimitive().isBoolean() && allowed.getAsBoolean();
    }

    private JsonArray runtimePolicies() {
        JsonArray policies = new JsonArray();
        Set<String> publicTypes = Set.copyOf(Arrays.stream(Environment.getInstance()
                .get("EA_SECURITY_PUBLIC_SERVICE_TYPES", "").split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
        for (ServiceCallDefinition definition : engine.getRegistry().listDefinitions()) {
            if (definition == null || definition.getServiceType() == null || definition.getServiceType().isBlank()) continue;
            policies.add(describe(definition, publicTypes));
        }
        return policies;
    }

    static JsonObject describe(ServiceCallDefinition definition, Set<String> publicTypes) {
        JsonObject row = new JsonObject();
        String type = definition.getServiceType();
        var annotations = definition.getAnnotations();
        String application = annotations != null && annotations.call != null ? annotations.call.applicationKey : null;
        if ((application == null || application.isBlank()) && annotations != null && annotations.monitored != null) {
            application = annotations.monitored.application;
        }
        if (application == null || application.isBlank()) application = type.split("\\.", 2)[0];
        String target = SecurityApplicationTargets.resolveSecuredItem(type, application, Environment.getInstance());
        boolean open = annotations != null && ((annotations.call != null && annotations.call.open)
                || (annotations.secured != null && annotations.secured.isPublic));
        boolean override = publicTypes.contains(type) || publicTypes.contains(target);
        String basis = open ? "Explicit public declaration in annotations.call.open or annotations.secured.isPublic."
                : override ? "Public access selected by the operator service-type allowlist."
                : SELF_RESOLUTION.contains(type) ? "Authenticated self-resolution service contract."
                : "Protected by default; SAFE evaluates the resolved service target and assignment scope.";
        open = open || override;
        row.addProperty("id", type);
        row.addProperty("target", target);
        row.addProperty("protection", open ? "public" : SELF_RESOLUTION.contains(type) ? "authenticated" : "capability");
        row.addProperty("source", definition.getSource());
        row.addProperty("basis", basis + " Domain checks and internal/worker exceptions remain separate.");
        row.addProperty("customerId", annotations != null && annotations.secured != null ? annotations.secured.customerId : null);
        row.addProperty("projectId", annotations != null && annotations.secured != null ? annotations.secured.projectId : null);
        row.addProperty("consoleId", SecurityApplicationTargets.resolveConsoleId(application, Environment.getInstance()));
        return row;
    }

    private static String resource(String path) {
        try (var stream = SecuredObjectsService.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException("Missing inventory SQL resource");
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) { throw new IllegalStateException("Cannot read inventory SQL", failure); }
    }
}
