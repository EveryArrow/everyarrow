package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.*;
import com.everyarrow.eventengine.core.services.runtime.*;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Domain tests with a capturing JDBC fixture; real schema constraints have separate PostgreSQL tests. */
class ImpersonationServiceTest {
    @Test void consoleSessionAdmitsSubjectBootstrapAndChecksEveryMutationThenEnds() {
        Fixture f = new Fixture(); f.outstanding = false;
        ServiceCall start = f.call(ImpersonationService.START);
        start.getParams().addProperty("target_principal_id", USER);
        assertTrue(f.before(start));
        ServiceCall bootstrap = f.consoleCall("get_console");
        assertTrue(f.before(bootstrap));
        assertEquals(USER, bootstrap.getSecurityContext().getPrincipalId());
        assertEquals(ADMIN, bootstrap.getSecurityContext().getAdministratorPrincipalId());
        assertTrue(bootstrap.getSecurityContext().getRoles().isEmpty());
        assertTrue(f.service.supportsPreparedHandler(bootstrap));
        f.service.complete(bootstrap, true);
        ServiceCall mutation = f.consoleCall(OP);
        assertTrue(f.before(mutation));
        assertEquals(OP, f.authorization.get("secured_item").getAsString());
        assertEquals(USER, f.authorization.getAsJsonObject("credential").get("principal_id").getAsString());
        f.service.complete(mutation, true);
        f.allowed = false;
        assertThrows(SecurityAccessDeniedException.class, () -> f.before(f.consoleCall(OP)));
        assertTrue(f.before(f.call(ImpersonationService.END)));
        assertFalse(f.outstanding);
    }
    @Test void consoleOwnerCannotAdmitWorkersOrSurviveHandlerReplacement() {
        Fixture f = new Fixture();
        assertThrows(SecurityAccessDeniedException.class, () -> f.before(f.consoleCall("swarm.runner.claim")));
        ServiceCall call = f.consoleCall("get_console");
        assertTrue(f.before(call));
        call.setHandler(new GenericProcessHandler(call.getEngine()));
        assertFalse(f.service.supportsPreparedHandler(call));
    }
    static final String ADMIN=id(1), USER=id(2), CUSTOMER=id(3), SESSION=id(4);
    static final String OP="EveryArrow.event_manager.project_insert";
    static String id(int value) { return new UUID(0,value).toString(); }
    static final SecurityBearerTokenVerifier.VerifiedBearerToken TOKEN=new SecurityBearerTokenVerifier.VerifiedBearerToken("verified-admin");

    @Test void actualMutationDispatchUsesTargetAndNeverAdminGrants() {
        Fixture f=new Fixture(); ServiceCall call=f.call(OP);
        call.getSecurityContext().addRole("EVERYARROW_ADMIN");
        call.getSecurityContext().addPermission("everything");
        assertTrue(f.before(call));
        assertEquals(USER,call.getSecurityContext().getPrincipalId());
        assertEquals(ADMIN,call.getSecurityContext().getAdministratorPrincipalId());
        assertTrue(call.getSecurityContext().getRoles().isEmpty());
        assertTrue(call.getSecurityContext().getPermissions().isEmpty());
        assertEquals(USER,f.authorization.getAsJsonObject("credential").get("principal_id").getAsString());
        assertEquals(CUSTOMER,call.getParams().get("customer_id").getAsString());
        assertTrue(f.outcomes.contains("DISPATCHED"));
        f.service.complete(call,true); assertTrue(f.outcomes.contains("SUCCEEDED"));
    }
    @Test void spoofedPrincipalAndCustomerAreRejected() {
        for (String field:List.of("principal_id","credential","_security","customer_id")) {
            Fixture f=new Fixture(); ServiceCall call=f.call(OP); call.getParams().addProperty(field,id(99));
            assertThrows(SecurityAccessDeniedException.class,()->f.before(call));
            assertTrue(f.outcomes.contains("DENIED")); assertNull(f.authorization);
        }
    }
    @Test void expiryRevocationMissingSessionAndCredentialTheftNeverFallBack() {
        for (int scenario=0;scenario<4;scenario++) {
            Fixture f=new Fixture(); ServiceCall call=f.call(OP);
            if (scenario==0) f.valid=false;
            if (scenario==1) call.getMetadata().remove("http.impersonation-session");
            if (scenario==2) f.binding="different-credential";
            if (scenario==3) call.putMetadata("http.impersonation-session",id(99));
            assertThrows(SecurityAccessDeniedException.class,()->f.before(call));
            assertNull(f.authorization); assertTrue(f.outcomes.contains("DENIED"));
        }
    }
    @Test void targetEligibilityAndTenantAreRevalidated() {
        for (int scenario=0;scenario<4;scenario++) {
            Fixture f=new Fixture(); if(scenario==0)f.targetCustomer=id(99);
            if(scenario==1)f.targetActive=false; if(scenario==2)f.targetAdmin=true; if(scenario==3)f.admin=false;
            assertThrows(SecurityAccessDeniedException.class,()->f.before(f.call(OP)));
            assertTrue(f.revoked); assertNull(f.authorization);
        }
    }
    @Test void nestedStartAndCrossTenantTargetAreRejected() {
        Fixture f=new Fixture(); assertThrows(SecurityAccessDeniedException.class,()->f.before(f.call(ImpersonationService.START)));
        f.outstanding=false; f.targetCustomer=id(99);
        ServiceCall start=f.call(ImpersonationService.START); start.getParams().addProperty("target_principal_id",USER);
        assertThrows(SecurityAccessDeniedException.class,()->f.before(start)); assertFalse(f.outstanding);
    }
    @Test void startStatusAndEndAreBackendOperations() {
        Fixture f=new Fixture(); f.outstanding=false;
        ServiceCall start=f.call(ImpersonationService.START); start.getParams().addProperty("target_principal_id",USER);
        assertTrue(f.before(start)); assertTrue(f.outstanding); assertTrue(f.outcomes.contains("STARTED"));
        assertTrue(f.before(f.call(ImpersonationService.STATUS)));
        f.admin=false; f.targetActive=false; f.valid=false;
        ServiceCall end=f.call(ImpersonationService.END); assertTrue(f.before(end));
        assertFalse(f.outstanding); assertEquals("ended",end.getSecurityContext().getImpersonationControlResult().get("status").getAsString());
    }
    @Test void deniedSafeAndReplayDoNotDispatch() {
        Fixture f=new Fixture(); f.allowed=false;
        assertThrows(SecurityAccessDeniedException.class,()->f.before(f.call(OP)));
        assertFalse(f.outcomes.contains("DISPATCHED"));
        f.allowed=true; f.replayed=true;
        assertThrows(SecurityAccessDeniedException.class,()->f.before(f.call(OP)));
    }
    @Test void unsupportedAsyncAndWorkerTransportAreRejectedBeforeAuthorization() {
        Fixture f=new Fixture(); assertThrows(SecurityAccessDeniedException.class,()->f.before(f.call("swarm.runner.claim")));
        ServiceCall queued=f.call(OP); queued.setSource(ServiceCallSource.QUEUE);
        assertThrows(SecurityAccessDeniedException.class,()->f.before(queued)); assertNull(f.authorization);
    }
    @Test void supportedChildRetainsActorSubjectAndIndependentAudit() {
        Fixture f=new Fixture(); ServiceCall parent=f.call(OP);
        try(var root=ImpersonationCallScope.enter(parent)) {
            f.before(parent);
            ServiceCall child=f.call(OP); child.setSource(ServiceCallSource.INTERNAL);
            try(var nested=ImpersonationCallScope.enter(child)) {
                assertTrue(f.before(child));
                assertEquals(ADMIN,child.getSecurityContext().getAdministratorPrincipalId());
                assertEquals(USER,child.getSecurityContext().getPrincipalId());
                assertEquals(parent.getId().toString(),child.getSecurityContext().getImpersonationParentCallId());
                assertNotEquals(parent.getSecurityContext().getImpersonationAuditId(),child.getSecurityContext().getImpersonationAuditId());
            }
        }
    }
    @Test void auditOutagePreventsDispatch() {
        Fixture f=new Fixture(); f.auditUnavailable=true;
        assertThrows(SecurityAuditException.class,()->f.before(f.call(OP)));
        assertFalse(f.outcomes.contains("DISPATCHED"));
    }
    @Test void missingCredentialsCannotUseASessionIdentifier() {
        Fixture f=new Fixture(); ServiceCall call=f.call(OP);
        assertThrows(SecurityAccessDeniedException.class,()->f.service.before(call,null,null,null));
        assertTrue(f.outcomes.contains("DENIED")); assertNull(f.authorization);
    }
    @Test void projectScopeCannotBeSpoofedForCustomerProjectCreation() {
        Fixture f=new Fixture(); ServiceCall call=f.call(OP);
        var target=new SecurityAuthorizationResolver.AuthorizationRequest(OP,OP,"Registered Events",null,
                SecurityContext.CredentialType.BEARER,"verified-admin",null,null,CUSTOMER,id(99));
        assertThrows(SecurityAccessDeniedException.class,()->f.service.before(call,TOKEN,"bound",target));
        assertNull(f.authorization);
    }

    @Test void statusProjectsEligibilityAndBothIdentitiesWithoutCredentials() {
        Fixture f=new Fixture(); f.outstanding=false;
        ServiceCall status=f.call(ImpersonationService.STATUS); f.before(status);
        JsonObject result=status.getSecurityContext().getImpersonationControlResult();
        assertTrue(result.get("can_start").getAsBoolean());
        assertEquals(ADMIN,result.getAsJsonObject("administrator").get("principal_id").getAsString());
        assertFalse(result.has("credential_binding"));
        f.outstanding=true; status=f.call(ImpersonationService.STATUS); f.before(status);
        result=status.getSecurityContext().getImpersonationControlResult();
        assertFalse(result.get("can_start").getAsBoolean());
        assertEquals(USER,result.getAsJsonObject("effective_user").get("principal_id").getAsString());
    }
    @Test void disablingStartsRetainsStatusEndAndOutstandingSessionGuard() {
        Fixture f=new Fixture(); ImpersonationService disabled=new ImpersonationService(f::connection,false);
        ServiceCall call=f.call(ImpersonationService.STATUS);
        assertTrue(disabled.before(call,TOKEN,"bound",null));
        assertFalse(call.getSecurityContext().getImpersonationControlResult().get("can_start").getAsBoolean());
        call=f.call(ImpersonationService.END); assertTrue(disabled.before(call,TOKEN,"bound",null));
        assertFalse(f.outstanding);
        ServiceCall start=f.call(ImpersonationService.START); start.getParams().addProperty("target_principal_id",USER);
        assertThrows(SecurityAccessDeniedException.class,()->disabled.before(start,TOKEN,"bound",null));
    }

    static final class Fixture {
        ServiceCall consoleCall(String operation) {
            ServiceCall call = call("console_query_dispatch");
            call.getEngine().getRegistry().getDefinition(call.getType()).setSource("plugin:everyarrow-console");
            call.setHandler(new ConsoleOwner(operation));
            call.getParams().addProperty("type", "fixture_console_operation");
            call.getParams().add("params", new JsonObject());
            return call;
        }
        boolean outstanding=true,valid=true,admin=true,targetActive=true,targetAdmin=false,allowed=true,replayed=false,revoked=false,auditUnavailable=false;
        String targetCustomer=CUSTOMER,binding="bound",session=SESSION;
        JsonObject authorization;
        final List<String> outcomes=new ArrayList<>();
        final ImpersonationService service=new ImpersonationService(this::connection);
        boolean before(ServiceCall call) { return service.before(call,TOKEN,"bound",new SecurityAuthorizationResolver.AuthorizationRequest(call.getType(),call.getType(),"Registered Events",null,SecurityContext.CredentialType.BEARER,"verified-admin",null,null,null,null)); }
        ServiceCall call(String type) {
            Engine engine=new Engine(); ServiceCallDefinition definition=new ServiceCallDefinition();
            definition.setServiceType(type); definition.setDbDatabase("EveryArrow"); definition.setDbSchema("event_manager"); definition.setDbFunction("project_insert");
            engine.getRegistry().registerDefinition(definition);
            ServiceCall call=new ServiceCall(engine); call.setType(type); call.setSource(ServiceCallSource.REST); call.setParams(new JsonObject());
            call.setHandler(new GenericProcessHandler(engine)); call.setSecurityContext(new SecurityContext());
            call.putMetadata("http.impersonation-session",session); call.putMetadata("http.impersonation-request",UUID.randomUUID().toString());
            return call;
        }
        Connection connection() {
            return proxy(Connection.class,(method,args)->method.equals("prepareStatement")?statement((String)args[0]):null);
        }
        PreparedStatement statement(String sql) {
            Map<Integer,String> params=new HashMap<>();
            return proxy(PreparedStatement.class,(method,args)-> {
                if(method.equals("setString")){params.put((Integer)args[0],(String)args[1]);return null;}
                if(method.equals("executeQuery"))return rows(sql,params);
                if(method.equals("execute")){
                    if((sql.contains("platform_runtime.impersonation_audit(") || sql.contains("platform_runtime.impersonation_complete("))) {
                        if(auditUnavailable)throw new SQLException("fixture audit outage");
                        outcomes.add(sql.contains("platform_runtime.impersonation_complete(")?params.get(2):params.get(8));
                    }
                    if(sql.contains("platform_runtime.impersonation_insert(")){outstanding=true;session=params.get(1);}
                    if(sql.contains("platform_runtime.impersonation_end("))outstanding=false;
                    if(sql.contains("platform_runtime.impersonation_revoke("))revoked=true;
                    return false;
                }
                return null;
            });
        }
        ResultSet rows(String sql,Map<Integer,String> params) {
            Object[] row=null;
            if((sql.contains("platform_runtime.impersonation_actor(") || sql.contains("platform_runtime.impersonation_subject("))) {
                boolean actor=sql.contains("platform_runtime.impersonation_actor(");
                row=actor?new Object[]{ADMIN,CUSTOMER,"verified-admin","admin@example.invalid",id(8),id(9),true,admin,"Administrator"}
                    :new Object[]{USER,targetCustomer,"target-subject","target@example.invalid",id(8),id(9),targetActive,targetAdmin,"Target user"};
            } else if(sql.contains("platform_runtime.impersonation_session(")) { if(outstanding)row=new Object[]{session,USER,CUSTOMER,binding,"2026-09-20T12:10:00Z",valid}; }
            else if(sql.contains("authorize_service_call")) {
                authorization=com.google.gson.JsonParser.parseString(params.get(1)).getAsJsonObject();
                row=new Object[]{"{\"authenticated\":true,\"customer_id\":\""+CUSTOMER+"\",\"authorized\":"+allowed+",\"principal_id\":\""+USER+"\",\"everyarrow_admin\":false}"};
            } else if(sql.contains("platform_runtime.impersonation_replay(")) { if(replayed)row=new Object[]{1}; }
            final Object[] values=row; final int[] cursor={0};
            return proxy(ResultSet.class,(method,args)->switch(method){
                case "next" -> values!=null && cursor[0]++==0;
                case "getTimestamp" -> Timestamp.from(java.time.Instant.parse((String) values[(Integer)args[0]-1]));
                case "getString","getBoolean" -> values[(Integer)args[0]-1];
                default -> null;
            });
        }
    }
    interface Invocation { Object call(String method,Object[] args) throws Throwable; }
    private record ConsoleOwner(String operation) implements com.everyarrow.eventengine.spi.handler.ServiceCallHandler, ImpersonationOperationHandler {
        @Override public String impersonationOperation(ServiceCall call) { return operation; }
        @Override public com.google.gson.JsonElement execute(JsonObject params, String type, String source) { return new JsonObject(); }
    }
    @SuppressWarnings("unchecked") static <T>T proxy(Class<T> type,Invocation invocation) {
        return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(self,method,args)->invocation.call(method.getName(),args));
    }
}
