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
import com.everyarrow.eventengine.internal.plugins.security.domain.ProjectSecurityServiceTypes;
import com.everyarrow.eventengine.internal.plugins.security.domain.SecurityUserRoleService;
import com.everyarrow.eventengine.spi.annotations.Secured;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.google.gson.JsonElement;

public class SecurityUserRoleProcessor extends BaseProcessor {

    private final SecurityUserRoleService userRoleService;

    public SecurityUserRoleProcessor() {
        this(new SecurityUserRoleService());
    }

    public SecurityUserRoleProcessor(SecurityUserRoleService userRoleService) {
        this.userRoleService = userRoleService;
    }

    @ServiceCallName(value = SecurityServiceContract.PRINCIPAL_SELECT_BY_CUSTOMER_ID, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement listCustomerPrincipals(ServiceCall call) {
        return userRoleService.listCustomerPrincipals(call);
    }

    @ServiceCallName(value = SecurityServiceContract.PRINCIPAL_ROLE_ASSIGNMENT_SELECT_BY_PRINCIPAL, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement listRoleAssignmentsByPrincipal(ServiceCall call) {
        return userRoleService.listRoleAssignmentsByPrincipal(call);
    }

    @ServiceCallName(value = ProjectSecurityServiceTypes.ASSIGNMENT_LIST, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement listProjectRoleAssignments(ServiceCall call) {
        return userRoleService.listProjectRoleAssignments(call);
    }

    @ServiceCallName(value = ProjectSecurityServiceTypes.PROJECTION, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:read"})
    public JsonElement getProjectSecurityProjection(ServiceCall call) {
        return userRoleService.getProjectSecurityProjection(call);
    }

    @ServiceCallName(value = SecurityServiceContract.PRINCIPAL_ROLE_ASSIGNMENT_INSERT, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:write"})
    public JsonElement assignRole(ServiceCall call) {
        return userRoleService.assignRole(call);
    }

    @ServiceCallName(value = ProjectSecurityServiceTypes.ASSIGNMENT_CREATE, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:write"})
    public JsonElement assignProjectRole(ServiceCall call) {
        return userRoleService.assignProjectRole(call);
    }

    @ServiceCallName(value = SecurityServiceContract.PRINCIPAL_ROLE_ASSIGNMENT_DELETE, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:write"})
    public JsonElement deleteRoleAssignment(ServiceCall call) {
        return userRoleService.deleteRoleAssignment(call);
    }

    @ServiceCallName(value = ProjectSecurityServiceTypes.ASSIGNMENT_REVOKE, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:write"})
    public JsonElement revokeProjectRoleAssignment(ServiceCall call) {
        return userRoleService.revokeProjectRoleAssignment(call);
    }
}
