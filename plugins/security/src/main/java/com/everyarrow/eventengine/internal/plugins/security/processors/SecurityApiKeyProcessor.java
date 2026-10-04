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
import com.everyarrow.eventengine.internal.plugins.security.domain.SecurityApiKeyService;
import com.everyarrow.eventengine.spi.annotations.RestRoute;
import com.everyarrow.eventengine.spi.annotations.Secured;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.google.gson.JsonElement;

public class SecurityApiKeyProcessor extends BaseProcessor {

    private final SecurityApiKeyService apiKeyService;

    public SecurityApiKeyProcessor() {
        this(new SecurityApiKeyService());
    }

    public SecurityApiKeyProcessor(SecurityApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @ServiceCallName(value = SecurityServiceContract.API_KEY_CREATE, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:write"})
    @RestRoute(path = "/api-keys-insert", method = "POST")
    public JsonElement insert(ServiceCall call) {
        return apiKeyService.insert(call.getParams());
    }

    @ServiceCallName(value = SecurityServiceContract.API_KEY_LIST_BY_PRINCIPAL, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    @RestRoute(path = "/api-keys/by-principal", method = "POST")
    public JsonElement listByPrincipal(ServiceCall call) {
        return apiKeyService.listByPrincipal(call.getParams());
    }

    @ServiceCallName(value = SecurityServiceContract.API_KEY_SELECT_BY_HASH, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    @RestRoute(path = "/api-keys-select-by-key", method = "POST")
    public JsonElement selectByKey(ServiceCall call) {
        return apiKeyService.selectByKey(call.getParams());
    }

    @ServiceCallName(value = SecurityServiceContract.CHECK_API_KEY_ACCESS, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    @RestRoute(path = "/api-key-access", method = "POST")
    public JsonElement checkAccess(ServiceCall call) {
        return apiKeyService.checkAccess(call.getParams());
    }

    @ServiceCallName(value = SecurityServiceContract.RESOLVE_CUSTOMER_SCOPE, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    @RestRoute(path = "/customer-scope/resolve", method = "GET")
    public JsonElement resolveCustomerScope(ServiceCall call) {
        return apiKeyService.resolveCustomerScope(call.getParams());
    }

    @ServiceCallName(value = SecurityServiceContract.RESOLVE_PRINCIPAL, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    @RestRoute(path = "/principal/resolve", method = "GET")
    public JsonElement resolvePrincipal(ServiceCall call) {
        return apiKeyService.resolvePrincipal(call.getParams());
    }

    @ServiceCallName(value = SecurityServiceContract.API_KEY_DELETE, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:write"})
    @RestRoute(path = "/api-keys-delete", method = "POST")
    public JsonElement delete(ServiceCall call) {
        return apiKeyService.delete(call.getParams());
    }

    @ServiceCallName(value = "security.access_control.api_key_select_by_key", applicationKey = "SECURITY")
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement selectApiKeyByKeyAlias(ServiceCall call) {
        return selectByKey(call);
    }

    @ServiceCallName(value = "security.access_control.api_key_select_by_principal", applicationKey = "SECURITY")
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement selectApiKeyByPrincipalAlias(ServiceCall call) {
        return apiKeyService.selectByUserId(call.getParams());
    }

    @ServiceCallName(value = "security.access_control.get_customer_id", applicationKey = "SECURITY")
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement getCustomerIdAlias(ServiceCall call) {
        return apiKeyService.getCustomerId(call.getParams());
    }

    @ServiceCallName(value = "security.access_control.get_user_id", applicationKey = "SECURITY")
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement getUserIdAlias(ServiceCall call) {
        return apiKeyService.getUserId(call.getParams());
    }
}
