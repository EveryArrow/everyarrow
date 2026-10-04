package com.everyarrow.eventengine.core.credits;

import com.everyarrow.utilities.environment.Environment;

import java.util.Locale;

/**
 * Chooses the execution-credit gate for this runtime.
 */
public final class ExecutionCreditGateFactory {
    public static final String MODE_CONFIG = "EA_EXECUTION_CREDITS_MODE";
    public static final String MODE_ALLOWING = "allowing";
    public static final String MODE_LOCAL = "local";
    public static final String ROWS_PER_CREDIT_CONFIG = "EA_EXECUTION_ROWS_PER_CREDIT";
    public static final String OPERATION_CREDITS_CONFIG = "EA_EXECUTION_OPERATION_CREDITS";

    private ExecutionCreditGateFactory() {
    }

    public static ExecutionCreditGate create() {
        return create(Environment.getInstance());
    }

    static ExecutionCreditGate create(Environment environment) {
        Environment env = environment == null ? Environment.getInstance() : environment;
        String mode = env.get(MODE_CONFIG, MODE_ALLOWING);
        String normalized = mode == null || mode.isBlank()
                ? MODE_ALLOWING
                : mode.trim().toLowerCase(Locale.ROOT);

        DefaultExecutionCreditPolicy policy = new DefaultExecutionCreditPolicy(
                positiveRate(env, ROWS_PER_CREDIT_CONFIG, DefaultExecutionCreditPolicy.PIPELINE_ROWS_PER_CREDIT),
                positiveRate(env, OPERATION_CREDITS_CONFIG, DefaultExecutionCreditPolicy.REST_SERVICE_CALL_CREDITS));
        return switch (normalized) {
            case MODE_ALLOWING -> new AllowingExecutionCreditGate(policy);
            case MODE_LOCAL -> new DbExecutionCreditGate(
                    policy,
                    new ExecutionCreditDbGateway());
            default -> throw new IllegalArgumentException(
                    "Unsupported " + MODE_CONFIG + " value: " + mode
                            + ". Expected '" + MODE_ALLOWING + "' or '" + MODE_LOCAL + "'.");
        };
    }

    private static long positiveRate(Environment environment, String name, long previousDefault) {
        try {
            long rate = Long.parseLong(environment.get(name, Long.toString(previousDefault)));
            if (rate <= 0) throw new NumberFormatException();
            return rate;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(name + " must be a positive integer", ex);
        }
    }
}
