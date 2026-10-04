/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

public final class ProjectSecurityServiceTypes {

    public static final String ASSIGNMENT_LIST = "security.access_control.project_role_assignment_list";
    public static final String ASSIGNMENT_CREATE = "security.access_control.project_role_assignment_create";
    public static final String ASSIGNMENT_REVOKE = "security.access_control.project_role_assignment_revoke";
    public static final String PROJECTION = "security.access_control.project_security_projection";

    private ProjectSecurityServiceTypes() {
    }
}
