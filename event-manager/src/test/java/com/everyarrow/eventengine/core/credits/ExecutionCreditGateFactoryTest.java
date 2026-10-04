package com.everyarrow.eventengine.core.credits;

import com.everyarrow.utilities.environment.Environment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ExecutionCreditGateFactoryTest {

    @Test
    void configuredOperationRateIsUsedRegardlessOfTransport() {
        Environment.put(ExecutionCreditGateFactory.OPERATION_CREDITS_CONFIG, "7");
        var gate = ExecutionCreditGateFactory.create(Environment.getInstance());
        var request = ExecutionCreditRequest.billable(ExecutionType.QUEUE_MESSAGE, "operation.run",
                "customer", null, "machine");
        assertEquals(7, gate.reserve(request).reservation().creditsReserved());
    }

    @Test
    void invalidConfiguredRatesFailBeforeCreatingAGate() {
        for (String invalid : new String[]{"0", "-1", "bad", "9223372036854775808"}) {
            Environment.put(ExecutionCreditGateFactory.ROWS_PER_CREDIT_CONFIG, invalid);
            assertThrows(IllegalArgumentException.class,
                    () -> ExecutionCreditGateFactory.create(Environment.getInstance()));
        }
    }

    @AfterEach
    void resetEnvironment() {
        Environment.reset();
    }

    @Test
    void defaultsToAllowingGate() {
        ExecutionCreditGate gate = ExecutionCreditGateFactory.create(Environment.getInstance());

        assertInstanceOf(AllowingExecutionCreditGate.class, gate);
    }

    @Test
    void localModeCreatesDbBackedGate() {
        Environment.put(ExecutionCreditGateFactory.MODE_CONFIG, ExecutionCreditGateFactory.MODE_LOCAL);

        ExecutionCreditGate gate = ExecutionCreditGateFactory.create(Environment.getInstance());

        assertInstanceOf(DbExecutionCreditGate.class, gate);
    }

    @Test
    void invalidModeFailsClearly() {
        Environment.put(ExecutionCreditGateFactory.MODE_CONFIG, "surprise");

        assertThrows(IllegalArgumentException.class,
                () -> ExecutionCreditGateFactory.create(Environment.getInstance()));
    }
}
