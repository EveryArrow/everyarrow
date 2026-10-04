package com.everyarrow.eventengine.core.hooks;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;

/**
 * A synchronous owner may describe a concrete operation for Security review.
 * This is not permission to execute: the provider still validates ownership,
 * session, tenant, target authorization and durable audit before admission.
 */
public interface ImpersonationOperationHandler {
    /** Canonical service identity, or null when this request cannot preserve delegation. */
    String impersonationOperation(ServiceCall call);
}
