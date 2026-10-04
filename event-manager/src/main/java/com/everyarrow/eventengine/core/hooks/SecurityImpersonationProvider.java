package com.everyarrow.eventengine.core.hooks;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;

/** Optional Security-owned delegation. Inputs come from verified credentials, never request identity hints. */
public interface SecurityImpersonationProvider {
    boolean before(ServiceCall call, SecurityBearerTokenVerifier.VerifiedBearerToken actor,
                   String credentialBinding, SecurityAuthorizationResolver.AuthorizationRequest target);

    void complete(ServiceCall call, boolean succeeded);

    /** Recheck the resolved handler after registry resolution, before invocation. */
    default boolean supportsPreparedHandler(ServiceCall call) {
        return call.getHandler() instanceof com.everyarrow.eventengine.core.services.runtime.GenericProcessHandler;
    }
}
