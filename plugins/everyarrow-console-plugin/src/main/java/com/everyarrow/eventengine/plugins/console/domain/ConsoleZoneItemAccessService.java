package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.*;
import java.sql.*;
import java.util.*;

/** Transactional authoring boundary for shared Console metadata. */
public final class ConsoleZoneItemAccessService {
    public JsonObject creationOptions(SecurityContext actor, JsonObject input) throws SQLException {
        SecuredObjectsService.requireActor(actor);
        String console = uuid(input, "console_id");
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            requireAdministrator(connection, actor);
            try (var query = connection.prepareStatement("SELECT platform_runtime.zone_creation_options(?::text)")) {
                query.setQueryTimeout(5); query.setString(1, console);
                try (var rows = query.executeQuery()) {
                    if (!rows.next()) throw new SQLException("Console authoring options unavailable");
                    JsonObject options = JsonParser.parseString(rows.getString(1)).getAsJsonObject();
                    options.add("catalog", catalog(connection, console));
                    return options;
                }
            }
        }
    }

    public JsonObject create(SecurityContext actor, JsonObject input) throws SQLException {
        SecuredObjectsService.requireActor(actor);
        String console = uuid(input, "console_id");
        String item = UUID.randomUUID().toString();
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            try {
                requireAdministrator(connection, actor);
                // Only existing canonical item contracts can be reused. No request-supplied
                // route, component, signal, template parameters or surface metadata is accepted.
                for (String key : Set.of("route_id", "route_path", "component_key", "signal", "signal_key", "metadata", "template_params"))
                    if (input.has(key)) throw new IllegalArgumentException("Select an existing Console item contract");
                try (var query = connection.prepareStatement("SELECT platform_runtime.zone_item_create(?::text,?::text,?::text)")) {
                    query.setQueryTimeout(5); query.setString(1, item); query.setString(2, console); query.setString(3, input.toString());
                    query.execute();
                }
                save(connection, input, item, console);
                JsonObject result = snapshot(connection, item, console);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                connection.rollback(); throw failure;
            }
        }
    }

    public JsonObject execute(SecurityContext actor, JsonObject input, boolean save) throws SQLException {
        SecuredObjectsService.requireActor(actor);
        String console = uuid(input, "console_id");
        String item = uuid(input, "id");
        try (Connection connection = ConnectionPool.getPostgresConnection()) {
            connection.setAutoCommit(false);
            try {
                requireAdministrator(connection, actor);
                // Serialize owning-service writers before reading the complete optimistic snapshot.
                try (var statement = connection.prepareStatement("SELECT * FROM platform_runtime.zone_item_lock(?::text,?::text)")) {
                    statement.setQueryTimeout(5); statement.setString(1,item); statement.setString(2,console);
                    try (var result=statement.executeQuery()) {
                        if (!result.next()) throw new SecurityAccessDeniedException("Editable Console item unavailable");
                    }
                }
                JsonObject snapshot = snapshot(connection, item, console);
                if (save) {
                    if (!text(input,"revision",64).equals(snapshot.get("revision").getAsString()))
                        throw new IllegalArgumentException("Console item changed. Reopen the editor before saving.");
                    save(connection, input, item, console);
                    snapshot = snapshot(connection, item, console);
                }
                connection.commit();
                return snapshot;
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    static void requireAdministrator(Connection connection, SecurityContext actor) throws SQLException {
        JsonObject identity = new JsonObject(); identity.addProperty("principal_id", actor.getPrincipalId());
        try (var statement=connection.prepareStatement("SELECT app_security.check_everyarrow_admin_access(?::json)")) {
            statement.setQueryTimeout(5); statement.setString(1,identity.toString());
            try (var result=statement.executeQuery()) {
                if (!result.next() || !SecuredObjectsService.authorized(JsonParser.parseString(result.getString(1))))
                    throw new SecurityAccessDeniedException("EveryArrow administrator access required to edit shared Console items");
            }
        }
    }

    private static JsonObject snapshot(Connection connection, String item, String console) throws SQLException {
        try (var statement=connection.prepareStatement("SELECT * FROM platform_runtime.zone_item_snapshot(?::text,?::text)")) {
            statement.setQueryTimeout(5); statement.setString(1,console); statement.setString(2,item);
            try (var result=statement.executeQuery()) {
                if (!result.next()) throw new SQLException("Console item snapshot unavailable");
                JsonObject snapshot=JsonParser.parseString(result.getString(1)).getAsJsonObject();
                if (snapshot.getAsJsonArray("requirements").size()>100)
                    throw new IllegalArgumentException("Item has too many requirement records for this editor");
                JsonArray requirements = new JsonArray();
                for (JsonElement value : snapshot.getAsJsonArray("requirements")) {
                    JsonObject row = value.getAsJsonObject(), visible = new JsonObject();
                    for (String key : List.of("capability_key", "is_required", "is_active_row"))
                        visible.add(key, row.get(key));
                    requirements.add(visible);
                }
                snapshot.add("requirements", requirements);
                snapshot.add("catalog", catalog(connection,console));
                return snapshot;
            }
        }
    }

    private static JsonArray catalog(Connection connection, String console) throws SQLException {
        try (var statement=connection.prepareStatement("SELECT * FROM platform_runtime.zone_capability_catalog(?::text)")) {
            statement.setQueryTimeout(5); statement.setString(1,console);
            JsonArray rows=new JsonArray();
            try (var result=statement.executeQuery()) {
                while(result.next()) {
                    JsonObject row=new JsonObject(); row.addProperty("id",result.getString(1));
                    row.addProperty("name",result.getString(2)); row.addProperty("scope",result.getString(3)); rows.add(row);
                }
            }
            if(rows.size()>500) throw new IllegalArgumentException("Capability catalog exceeds editor limit");
            return rows;
        }
    }

    private static void save(Connection connection, JsonObject input, String item, String console) throws SQLException {
        String name=text(input,"name",255), icon=text(input,"ui_icon",255);
        String description=input.has("description") && !input.get("description").isJsonNull()
                ? text(input,"description",4000) : null;
        JsonElement orderValue=input.get("menu_order");
        if(orderValue==null || !orderValue.isJsonPrimitive() || !orderValue.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Menu order must be a nonnegative integer");
        int order;
        try {order=orderValue.getAsBigDecimal().intValueExact();}
        catch(ArithmeticException failure) {throw new IllegalArgumentException("Menu order must be a nonnegative integer");}
        if(order<0) throw new IllegalArgumentException("Menu order must be a nonnegative integer");
        String mode=text(input,"protectionMode",32);
        if(!Set.of("preserve","public","authenticated","capability").contains(mode))
            throw new IllegalArgumentException("Unsupported protection mode");
        JsonArray ids=input.has("capabilityIds") && input.get("capabilityIds").isJsonArray()
                ? input.getAsJsonArray("capabilityIds") : null;
        if(ids==null || ids.size()>50 || (mode.equals("capability") ? ids.isEmpty() : !ids.isEmpty()))
            throw new IllegalArgumentException("Invalid capability selection");
        Set<String> unique=new HashSet<>(); List<String> keys=new ArrayList<>();
        for(JsonElement value:ids) {
            if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Invalid capability identity");
            String id=SecuredObjectsRequest.uuid(value.getAsString());
            if(!unique.add(id)) throw new IllegalArgumentException("Duplicate capability");
            try(var statement=connection.prepareStatement("SELECT * FROM platform_runtime.zone_capability_lock(?::text,?::text)")) {
                statement.setQueryTimeout(5); statement.setString(1,id); statement.setString(2,console);
                try(var result=statement.executeQuery()) {
                    if(!result.next()) throw new IllegalArgumentException("Selected capability is unavailable in this console");
                    String key=result.getString(1);
                    if(keys.contains(key)) throw new IllegalArgumentException("Duplicate capability requirement");
                    keys.add(key);
                }
            }
        }
        try(var statement=connection.prepareStatement("SELECT * FROM platform_runtime.zone_item_update(?::text,?::text,?::text,?::text,?::text,?::text,?::text)")) {
            statement.setQueryTimeout(5); statement.setString(1,name); statement.setString(2,description);
            statement.setString(3,icon); statement.setInt(4,order); statement.setString(5,mode);
            statement.setString(6,mode); statement.setString(7,item); statement.execute();
        }
        if(mode.equals("preserve")) return;
        // Retain historical rows; replace active requirements only after explicit policy selection.
        try(var statement=connection.prepareStatement("SELECT * FROM platform_runtime.zone_requirements_retire(?::text)")) {
            statement.setQueryTimeout(5); statement.setString(1,item); statement.execute();
        }
        for(String key:keys) {
            try(var statement=connection.prepareStatement("SELECT * FROM platform_runtime.zone_requirement_insert(?::text,?::text,?::text)")) {
                statement.setQueryTimeout(5); statement.setString(1,UUID.randomUUID().toString());
                statement.setString(2,item); statement.setString(3,key); statement.execute();
            }
        }
    }

    private static String uuid(JsonObject input,String key) {return SecuredObjectsRequest.uuid(text(input,key,36));}
    private static String text(JsonObject input,String key,int max) {
        JsonElement value=input.get(key);
        if(value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().isBlank() || value.getAsString().length()>max)
            throw new IllegalArgumentException("Invalid " + key);
        return value.getAsString().trim();
    }
}
