/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.processors;

import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.internal.plugins.security.domain.SecurityAccessControlService;
import com.everyarrow.eventengine.spi.annotations.Secured;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.google.gson.JsonElement;

public class SecurityAccessControlProcessor extends BaseProcessor {

    private final SecurityAccessControlService accessControlService;

    public SecurityAccessControlProcessor() {
        this(new SecurityAccessControlService());
    }

    public SecurityAccessControlProcessor(SecurityAccessControlService accessControlService) {
        this.accessControlService = accessControlService;
    }

    @ServiceCallName(value = SecurityServiceContract.CHECK_EVERYARROW_ADMIN_ACCESS, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement checkEveryArrowAdminAccess(ServiceCall call) {
        return accessControlService.checkEveryArrowAdminAccess(call.getParams());
    }

    @ServiceCallName(value = SecurityServiceContract.AUTHORIZE_SERVICE_CALL, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement authorizeServiceCall(ServiceCall call) {
        return accessControlService.authorizeServiceCall(call.getParams());
    }
}
