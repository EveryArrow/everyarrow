package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.eventengine.core.hooks.*;
import com.everyarrow.eventengine.core.services.runtime.*;
import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.*;
import java.sql.*;
import java.util.Set;
import java.util.UUID;

/** Persistent delegation; SAFE still owns permissions. All database work is synchronous and bounded. */
public final class ImpersonationService implements SecurityImpersonationProvider {
    @FunctionalInterface
    interface Connections { Connection open() throws SQLException; }
    private final Connections connections;
    private final boolean startEnabled;
    public ImpersonationService() { this(true); }
    public ImpersonationService(boolean startEnabled) { this(ConnectionPool::getPostgresConnection, startEnabled); }
    ImpersonationService(Connections connections) { this(connections, true); }
    ImpersonationService(Connections connections, boolean startEnabled) {
        this.connections = connections; this.startEnabled = startEnabled;
    }

    public static final String START = "security.impersonation.start";
    public static final String STATUS = "security.impersonation.status";
    public static final String END = "security.impersonation.end";
    private static final Set<String> CONTROLS = Set.of(START, STATUS, END);
    // Only source-traced, synchronous owners are admitted. No wildcard or worker fallback.
    private static final Set<String> OPERATIONS = Set.of(
            "EveryArrow.event_manager.project_insert", "EveryArrow.event_manager.project_select_one",
            "EveryArrow.event_manager.project_select_by_customer_id");
    private static final Set<String> IDENTITY_FIELDS = Set.of("principal_id", "auth_provider_id", "email",
            "api_key", "credential", "_security", "client_id", "customer_principal_id");

    @Override
    public boolean before(ServiceCall call, SecurityBearerTokenVerifier.VerifiedBearerToken verified,
                          String binding, SecurityAuthorizationResolver.AuthorizationRequest target) {
        boolean control = CONTROLS.contains(call.getType());
        String presented = header(call, "http.impersonation-session");
        if (verified == null && !control && presented == null
                && (call.getSecurityContext() == null || call.getSecurityContext().getImpersonationSessionId() == null)) return false;
        try (Connection db = connections.open()) {
            db.setAutoCommit(false);
            Actor actor = verified == null ? null : actor(db, verified.authProviderId());
            if (actor == null) {
                audit(db, null, null, null, call, null, "DENIED"); db.commit();
                throw denied();
            }
            // Serializes start/end/revalidation on all instances, including an absent session row.
            execute(db, "SELECT pg_advisory_xact_lock(hashtextextended(?::text,137))", actor.id());
            Session session = session(db, actor.id());
            if (!control && session == null) {
                if (presented != null || call.getSecurityContext().getImpersonationSessionId() != null) {
                    audit(db, null, actor.id(), null, call, null, "DENIED"); db.commit(); throw denied();
                }
                db.commit(); return false;
            }
            try {
                if (call.getSource() != ServiceCallSource.REST
                        && !(call.getSource() == ServiceCallSource.INTERNAL
                        && call.getSecurityContext().getImpersonationParentCallId() != null)) throw denied();
                if (control) {
                    if (call.getSecurityContext().getImpersonationParentCallId() != null) throw denied();
                    JsonObject result = control(db, actor, session, binding, call);
                    SecurityContext context = new SecurityContext();
                    context.setAuthenticated(true); context.setPrincipalId(actor.id());
                    context.setAdministratorPrincipalId(actor.id()); context.setCustomerId(actor.customer());
                    context.setCredentialType(SecurityContext.CredentialType.BEARER);
                    context.setImpersonationControlResult(result); call.setSecurityContext(context);
                    db.commit(); return true;
                }
                Actor subject = actorById(db, session.subject());
                if (!actor.eligibleAdmin() || subject == null || !subject.activeHuman() || subject.admin()
                        || !actor.customer().equals(subject.customer())) {
                    execute(db, "SELECT * FROM platform_runtime.impersonation_revoke(?::text)", session.id());
                    throw denied();
                }
                if (!session.valid() || !session.binding().equals(binding) || !session.id().equals(presented)) throw denied();
                if (!supportedOwner(call)) throw denied();
                JsonObject params = operationParams(call);
                if (params == null || IDENTITY_FIELDS.stream().anyMatch(params::has)
                        || IDENTITY_FIELDS.stream().anyMatch(call.getParams()::has)) throw denied();
                if (params.has("customer_id") && !actor.customer().equals(value(params,"customer_id"))) throw denied();
                if (target.customerIdHint() != null && !actor.customer().equals(target.customerIdHint())) throw denied();
                String operation = operation(call);
                String project = operation.endsWith("project_select_one") ? uuid(value(params,"id"))
                        : value(params,"project_id") == null ? null : uuid(value(params,"project_id"));
                if (project != null && !exists(db, "SELECT * FROM platform_runtime.impersonation_project(?::text,?::text)", project, actor.customer())) throw denied();
                if (target.targetProjectId() != null && !target.targetProjectId().equals(project)) throw denied();
                UUID request = UUID.fromString(header(call, "http.impersonation-request"));
                if (exists(db, "SELECT * FROM platform_runtime.impersonation_replay(?::text,?::text)", session.id(), request.toString())) throw denied();
                // Bootstrap is authenticated self-discovery. Console filters every item through
                // SAFE with this subject; it must not inherit the administrator's menu grants.
                if (!isBootstrap(operation) && !authorize(db, target, subject, project, operation)) throw denied();
                String auditId = audit(db, session.id(), actor.id(), subject.id(), call, request.toString(), "DISPATCHED");
                SecurityContext effective = new SecurityContext();
                effective.setAuthenticated(true); effective.setCredentialType(SecurityContext.CredentialType.BEARER);
                effective.setAdministratorPrincipalId(actor.id()); effective.setImpersonationSessionId(session.id());
                effective.setImpersonationAuditId(auditId); effective.setPrincipalId(subject.id());
                effective.setImpersonationParentCallId(call.getSecurityContext().getImpersonationParentCallId());
                effective.setCustomerId(subject.customer()); effective.setClientId(subject.client());
                effective.setCustomerPrincipalId(subject.customerPrincipal()); effective.setAuthProviderId(subject.authSubject());
                effective.setEmail(subject.email()); effective.setServiceType(call.getType()); effective.setCallSource(call.getSource());
                call.setSecurityContext(effective);
                params.addProperty("customer_id", subject.customer());
                // These owners consume customer scope only; do not pass the administrator credential to handlers.
                db.commit(); return true;
            } catch (RuntimeException rejection) {
                audit(db, session == null ? null : session.id(), actor.id(), session == null ? attemptedSubject(call) : session.subject(), call, null, "DENIED");
                db.commit(); throw denied();
            } catch (SQLException failure) {
                db.rollback(); throw failure;
            }
        } catch (SQLException failure) { throw new SecurityAuditException(); }
    }

    private JsonObject control(Connection db, Actor actor, Session session, String binding, ServiceCall call) throws SQLException {
        if (END.equals(call.getType())) {
            // Recovery requires the same authenticated identity, not current admin/target eligibility.
            if (session != null) execute(db, "SELECT * FROM platform_runtime.impersonation_end(?::text)", session.id());
            audit(db, session == null ? null : session.id(), actor.id(), session == null ? null : session.subject(), call, null, "ENDED");
            JsonObject result = new JsonObject(); result.addProperty("status", "ended"); return result;
        }
        if (START.equals(call.getType())) {
            if (!startEnabled || session != null || !actor.eligibleAdmin()) throw denied();
            String subjectId = uuid(value(call.getParams(), "target_principal_id"));
            Actor subject = actorById(db, subjectId);
            if (subject == null || !subject.activeHuman() || subject.admin() || actor.id().equals(subject.id())
                    || !actor.customer().equals(subject.customer())) throw denied();
            String id = UUID.randomUUID().toString();
            execute(db, "SELECT * FROM platform_runtime.impersonation_insert(?::text,?::text,?::text,?::text,?::text)",
                    id, actor.id(), subject.id(), actor.customer(), binding);
            session = session(db, actor.id());
            audit(db, id, actor.id(), subject.id(), call, null, "STARTED");
        } else {
            audit(db, session == null ? null : session.id(), actor.id(), session == null ? null : session.subject(), call, null, "STATUS");
        }
        JsonObject result = new JsonObject();
        result.addProperty("can_start", startEnabled && session == null && actor.eligibleAdmin());
        result.add("administrator", profile(actor));
        result.addProperty("status", session == null ? "none" : session.valid() && actor.eligibleAdmin() ? "active" : "invalid");
        if (session != null) {
            Actor subject = actorById(db, session.subject());
            boolean eligible = actor.eligibleAdmin() && subject != null && subject.activeHuman() && !subject.admin()
                    && actor.customer().equals(subject.customer());
            if (!eligible) execute(db, "SELECT * FROM platform_runtime.impersonation_revoke(?::text)", session.id());
            if (!eligible || !session.binding().equals(binding)) result.addProperty("status", "invalid");
            result.addProperty("session_id", session.id()); result.addProperty("administrator_id", actor.id());
            result.addProperty("effective_principal_id", session.subject()); result.addProperty("customer_id", session.customer());
            result.addProperty("expires_at", session.expires());
            Actor visibleSubject = subject != null && session.customer().equals(subject.customer()) ? subject : null;
            JsonObject effective = visibleSubject == null ? new JsonObject() : profile(visibleSubject);
            effective.addProperty("principal_id", session.subject());
            effective.addProperty("customer_id", session.customer());
            if (visibleSubject == null) effective.addProperty("display_name", session.subject());
            result.add("effective_user", effective);
        }
        return result;
    }

    private static JsonObject profile(Actor actor) {
        JsonObject profile = new JsonObject();
        profile.addProperty("principal_id", actor.id());
        profile.addProperty("customer_id", actor.customer());
        profile.addProperty("display_name", actor.name() == null || actor.name().isBlank() ? actor.id() : actor.name());
        return profile;
    }

    private boolean supportedOwner(ServiceCall call) {
        if (call.getEngine() == null) return false;
        Object handler = call.getHandler() == null ? call.getEngine().getRegistry().get(call.getType()) : call.getHandler();
        if (isConsoleDispatch(call)) {
            var definition = call.getEngine().getRegistry().getDefinition(call.getType());
            if (!(handler instanceof ImpersonationOperationHandler owner) || definition == null
                    || !"plugin:everyarrow-console".equals(definition.getSource())) return false;
            String operation = owner.impersonationOperation(call);
            return operation != null && (isBootstrap(operation) || OPERATIONS.contains(operation));
        }
        if (!OPERATIONS.contains(call.getType())) return false;
        if (!(handler instanceof GenericProcessHandler)) return false;
        var definition = call.getEngine().getRegistry().getDefinition(call.getType());
        if (definition == null) return false;
        return "EveryArrow".equals(definition.getDbDatabase())
                && "event_manager".equals(definition.getDbSchema())
                && call.getType().equals("EveryArrow.event_manager." + definition.getDbFunction())
                && (definition.getAnnotations() == null || definition.getAnnotations().databaseConnection == null);
    }

    @Override
    public boolean supportsPreparedHandler(ServiceCall call) { return supportedOwner(call); }

    private static boolean isConsoleDispatch(ServiceCall call) {
        return Set.of("console_query_dispatch", "console_event_dispatch").contains(call.getType());
    }
    private static String operation(ServiceCall call) {
        if (isConsoleDispatch(call) && call.getEngine() != null) {
            Object handler = call.getHandler() == null ? call.getEngine().getRegistry().get(call.getType()) : call.getHandler();
            if (handler instanceof ImpersonationOperationHandler owner) {
                String operation = owner.impersonationOperation(call);
                if (operation != null) return operation;
            }
        }
        return call.getType();
    }
    private static JsonObject operationParams(ServiceCall call) {
        if (!isConsoleDispatch(call)) return call.getParams();
        JsonElement params = call.getParams().get("params");
        return params != null && params.isJsonObject() ? params.getAsJsonObject() : null;
    }
    private static boolean isBootstrap(String operation) {
        return "get_console".equals(operation) || "get_user_cmd".equals(operation);
    }

    private boolean authorize(Connection db, SecurityAuthorizationResolver.AuthorizationRequest target, Actor subject, String project, String operation) throws SQLException {
        JsonObject request = new JsonObject(); request.addProperty("service_type", operation);
        request.addProperty("secured_item", operation); request.addProperty("secured_object_type_name", target.securedObjectTypeName());
        request.addProperty("console_id", target.targetConsoleId()); request.addProperty("customer_id_hint", subject.customer());
        request.addProperty("project_id", project);
        JsonObject credential = new JsonObject(); credential.addProperty("principal_id", subject.id()); request.add("credential", credential);
        try (PreparedStatement query = statement(db,"SELECT app_security.authorize_service_call(?::json)",request.toString()); ResultSet row = query.executeQuery()) {
            if (!row.next()) return false;
            JsonObject decision = JsonParser.parseString(row.getString(1)).getAsJsonObject();
            return bool(decision, "authenticated") && bool(decision, "authorized") && !bool(decision, "everyarrow_admin")
                    && subject.customer().equals(value(decision,"customer_id"))
                    && subject.id().equals(value(decision,"principal_id"));
        }
    }

    @Override
    public void complete(ServiceCall call, boolean succeeded) {
        SecurityContext context = call == null ? null : call.getSecurityContext();
        if (context == null || context.getImpersonationAuditId() == null) return;
        try (Connection db = connections.open()) {
            db.setAutoCommit(true);
            execute(db, "SELECT * FROM platform_runtime.impersonation_complete(?::text,?::text,?::text)", UUID.randomUUID().toString(), succeeded ? "SUCCEEDED" : "FAILED", context.getImpersonationAuditId());
            context.setImpersonationAuditId(null);
        } catch (SQLException failure) { throw new SecurityAuditException(); }
    }

    private Actor actor(Connection db, String subject) throws SQLException { return loadActor(db, "SELECT * FROM platform_runtime.impersonation_actor(?::text)",subject); }
    private Actor actorById(Connection db, String id) throws SQLException { return loadActor(db, "SELECT * FROM platform_runtime.impersonation_subject(?::text)",id); }
    private Actor loadActor(Connection db, String sql, String identity) throws SQLException {
        try (PreparedStatement query = statement(db,sql,identity); ResultSet row=query.executeQuery()) {
            if (!row.next()) return null;
            Actor actor = new Actor(row.getString(1),row.getString(2),row.getString(3),row.getString(4),row.getString(5),row.getString(6),row.getBoolean(7),row.getBoolean(8),row.getString(9));
            return row.next() ? null : actor;
        }
    }
    private Session session(Connection db, String actor) throws SQLException {
        try (PreparedStatement query=statement(db,"SELECT * FROM platform_runtime.impersonation_session(?::text)",actor); ResultSet row=query.executeQuery()) {
            return row.next() ? new Session(row.getString(1),row.getString(2),row.getString(3),row.getString(4),row.getTimestamp(5).toInstant().toString(),row.getBoolean(6)) : null;
        }
    }
    private String audit(Connection db, String session, String actor, String subject, ServiceCall call, String request, String outcome) throws SQLException {
        String id=UUID.randomUUID().toString();
        execute(db,"SELECT * FROM platform_runtime.impersonation_audit(?::text,?::text,?::text,?::text,?::text,?::text,?::text,?::text)",id,session,actor,subject,operation(call),request,call.getSecurityContext() == null ? null : call.getSecurityContext().getImpersonationParentCallId(),outcome);
        return id;
    }
    private static PreparedStatement statement(Connection db, String sql, String... values) throws SQLException {
        PreparedStatement query=db.prepareStatement(sql); query.setQueryTimeout(5);
        for (int index=0;index<values.length;index++) query.setString(index+1,values[index]);
        return query;
    }
    private static void execute(Connection db, String sql, String... values) throws SQLException {
        try (PreparedStatement query=statement(db,sql,values)) { query.execute(); }
    }
    private static boolean exists(Connection db, String sql, String... values) throws SQLException {
        try (PreparedStatement query=statement(db,sql,values); ResultSet row=query.executeQuery()) { return row.next(); }
    }
    private static String header(ServiceCall call, String name) { Object value=call.getMetadata(name); return value instanceof String text ? text : null; }
    private static String value(JsonObject json, String name) { return json!=null && json.has(name) && !json.get(name).isJsonNull() ? json.get(name).getAsString() : null; }
    private static boolean bool(JsonObject json, String name) { JsonElement value=json.get(name); return value!=null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean(); }
    private static String attemptedSubject(ServiceCall call) {
        try { return uuid(value(call.getParams(), "target_principal_id")); }
        catch (RuntimeException invalid) { return null; }
    }
    private static String uuid(String value) { return UUID.fromString(value).toString(); }
    private static SecurityAccessDeniedException denied() { return new SecurityAccessDeniedException("Impersonation denied or invalid; explicitly end the session to resume administrator access"); }
    private record Actor(String id,String customer,String authSubject,String email,String client,String customerPrincipal,boolean activeHuman,boolean admin,String name) { boolean eligibleAdmin() { return activeHuman && admin; } }
    private record Session(String id,String subject,String customer,String binding,String expires,boolean valid) {}
}
