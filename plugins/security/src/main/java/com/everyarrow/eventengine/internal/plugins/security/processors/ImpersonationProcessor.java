package com.everyarrow.eventengine.internal.plugins.security.processors;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.internal.plugins.security.domain.ImpersonationService;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.everyarrow.eventengine.spi.annotations.RestRoute;
import com.google.gson.JsonObject;

/** Control operations are authorized by the installed Security provider, independent of target menu access. */
public final class ImpersonationProcessor extends BaseProcessor {
    @ServiceCallName(value=ImpersonationService.START, applicationKey="SECURITY", open=false)
    @RestRoute(path="/security/impersonation/start", method="POST")
    public JsonObject start(ServiceCall call) { return result(call); }
    @ServiceCallName(value=ImpersonationService.STATUS, applicationKey="SECURITY", open=false)
    @RestRoute(path="/security/impersonation/status", method="POST")
    public JsonObject status(ServiceCall call) { return result(call); }
    @ServiceCallName(value=ImpersonationService.END, applicationKey="SECURITY", open=false)
    @RestRoute(path="/security/impersonation/end", method="POST")
    public JsonObject end(ServiceCall call) { return result(call); }
    private JsonObject result(ServiceCall call) {
        if (call.getSecurityContext()==null || call.getSecurityContext().getImpersonationControlResult()==null) throw new SecurityAccessDeniedException("Impersonation provider unavailable");
        return call.getSecurityContext().getImpersonationControlResult();
    }
}
