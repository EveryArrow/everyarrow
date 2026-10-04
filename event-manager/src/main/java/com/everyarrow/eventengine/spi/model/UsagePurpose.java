package com.everyarrow.eventengine.spi.model;

/** Registry-owned purpose; transports and request parameters cannot choose billing policy. */
public enum UsagePurpose {
    OPERATION,
    AUTHORING,
    CONTROL,
    /** The invoked worker owns usage. Dispatch is not another execution unit. */
    DELEGATED_EXECUTION
}
