package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.*;
import java.sql.SQLException;
import java.nio.charset.StandardCharsets;

/** Scoped inspection of existing effective grant provenance, not an execution decision. */
public final class EffectiveCapabilityInspectionService {
    public JsonObject list(SecurityContext actor, JsonObject input) throws SQLException {
        SecuredObjectsService.requireActor(actor);
        SecuredObjectsRequest scope = SecuredObjectsRequest.parse(input);
        JsonElement target = input.get("principal_id");
        if (target == null || !target.isJsonPrimitive() || !target.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("A target principal is required");
        String principal = SecuredObjectsRequest.uuid(target.getAsString());
        try (var connection = ConnectionPool.getPostgresConnection()) {
            connection.setReadOnly(true); connection.setAutoCommit(false);
            connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
            try {
                String customer = SecuredObjectsService.authorize(connection, actor, scope);
                try (var query = connection.prepareStatement("SELECT * FROM platform_runtime.security_inspection_principal(?::text,?::text)")) {
                    query.setQueryTimeout(5); query.setString(1, principal); query.setString(2, customer);
                    try (var result = query.executeQuery()) {
                        if (!result.next()) throw new SecurityAccessDeniedException("Principal inspection access denied");
                    }
                }
                JsonObject params = new JsonObject(); params.addProperty("principalId", principal);
                params.addProperty("customerId", customer); params.addProperty("consoleId", scope.consoleId());
                params.addProperty("projectId", scope.projectId());
                try (var query = connection.prepareStatement(sql())) {
                    query.setQueryTimeout(10); query.setString(1, params.toString());
                    try (var result = query.executeQuery()) {
                        if (!result.next()) throw new SQLException("Effective grants unavailable");
                        JsonArray grants = JsonParser.parseString(result.getString(1)).getAsJsonArray();
                        if (grants.size() > 500) throw new IllegalArgumentException("More than 500 grant sources; narrow the inspection scope");
                        params.add("capabilities", grants); params.addProperty("evidence", "recorded-grants");
                        connection.commit(); return params;
                    }
                }
            } catch (SQLException | RuntimeException failure) { connection.rollback(); throw failure; }
        }
    }
    private static String sql() {
        try (var stream = EffectiveCapabilityInspectionService.class.getResourceAsStream("/security/effective-capabilities.sql")) {
            if (stream == null) throw new IllegalStateException("Effective grant query unavailable");
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException failure) { throw new IllegalStateException("Effective grant query unavailable", failure); }
    }
}
