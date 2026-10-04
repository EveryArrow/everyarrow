package com.everyarrow.dittoe.swarm.runner.activemq.queue;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RunnerCommandDeliveryPolicyTest {
    @Test
    void malformedCommandRetriesAreBounded() {
        assertEquals(RunnerCommandDeliveryPolicy.Disposition.RETRY,
                RunnerCommandDeliveryPolicy.disposition(4, 5));
        assertEquals(RunnerCommandDeliveryPolicy.Disposition.DISCARD_POISON,
                RunnerCommandDeliveryPolicy.disposition(5, 5));
        assertEquals(RunnerCommandDeliveryPolicy.Disposition.DISCARD_POISON,
                RunnerCommandDeliveryPolicy.disposition(6, 5));
    }

    @Test
    void invalidRetryConfigurationFailsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> RunnerCommandDeliveryPolicy.disposition(1, 0));
    }
}
