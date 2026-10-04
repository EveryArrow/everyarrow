/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.core.services.runtime;

/**
 * Stable metadata keys used by optional platform plugins for internal work.
 */
public final class InternalCallMetadata {

    /** Set only by trusted read-only platform readiness probes, never transport parameters. */
    public static final String INSTALLATION_HEALTH_PROBE = "installation.internalHealthProbe";

    public static final String INSTALLATION_ADMITTED = "installation.admitted";
    public static final String INSTALLATION_COMPLETION_CALL = "installation.internalCompletion";

    public static final String PERCH_LIFECYCLE_CALL = "perch.internalCall";

    private InternalCallMetadata() {
    }
}
