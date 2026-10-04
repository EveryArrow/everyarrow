package com.everyarrow.eventengine.core.credits;

/**
 * Customer-local finance objects in the runtime's configured EveryArrow database.
 */
public final class ExecutionCreditDataModel {
    public static final String SCHEMA_NAME = "finance";
    public static final String USAGE_EVENT_TABLE = "execution_usage_event";
    public static final String RESERVATION_TABLE = "execution_credit_reservation";
    public static final String LICENSE_TABLE = "execution_license";

    private ExecutionCreditDataModel() {
    }
}
