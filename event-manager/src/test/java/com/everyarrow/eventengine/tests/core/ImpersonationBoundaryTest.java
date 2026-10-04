package com.everyarrow.eventengine.tests.core;

import com.everyarrow.eventengine.core.hooks.*;
import com.everyarrow.eventengine.core.services.runtime.*;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImpersonationBoundaryTest {
    @Test void unavailableProviderRejectsExplicitSessionInsteadOfAdministratorFallback() {
        var registry=new SecurityProviderRegistry(); ServiceCall call=new ServiceCall();
        call.setType("example.operation"); call.putMetadata("http.impersonation-session","session");
        assertThrows(SecurityAccessDeniedException.class,()->registry.before(call,null,null,null));
    }
    @Test void copiesRetainAttributionButNeverReuseAuditOrControlResult() {
        SecurityContext context=new SecurityContext(); context.setPrincipalId("target");
        context.setAdministratorPrincipalId("admin"); context.setImpersonationSessionId("session");
        context.setImpersonationAuditId("audit"); context.setImpersonationControlResult(new JsonObject());
        SecurityContext copy=context.copy(); assertEquals("admin",copy.getAdministratorPrincipalId());
        assertEquals("target",copy.getPrincipalId()); assertEquals("session",copy.getImpersonationSessionId());
        assertNull(copy.getImpersonationAuditId()); assertNull(copy.getImpersonationControlResult());
    }
    @Test void synchronousChildCannotReplaceTargetWithWorkerAndScopeIsCleared() {
        ServiceCall parent=new ServiceCall(); SecurityContext security=new SecurityContext();
        security.setPrincipalId("target"); security.setAdministratorPrincipalId("admin");
        security.setImpersonationSessionId("session"); parent.setSecurityContext(security);
        try(var root=ImpersonationCallScope.enter(parent)) {
            ServiceCall child=new ServiceCall(); SecurityContext worker=new SecurityContext();
            worker.setPrincipalId("worker"); child.setSecurityContext(worker);
            try(var nested=ImpersonationCallScope.enter(child)) {
                assertEquals("target",child.getSecurityContext().getPrincipalId());
                assertEquals(parent.getId().toString(),child.getSecurityContext().getImpersonationParentCallId());
            }
        }
        ServiceCall next=new ServiceCall();
        try(var scope=ImpersonationCallScope.enter(next)) { assertNull(next.getSecurityContext()); }
    }
    @Test void mandatoryAuditFailureIsNotSwallowedByHookManager() {
        HookManager manager=new HookManager(null);
        manager.register(new ServiceHook(){
            public void before(ServiceCall call){}
            public void after(ServiceCall call,Object result){throw new SecurityAuditException();}
        });
        assertThrows(SecurityAuditException.class,()->manager.after(new ServiceCall(),null));
    }
}
