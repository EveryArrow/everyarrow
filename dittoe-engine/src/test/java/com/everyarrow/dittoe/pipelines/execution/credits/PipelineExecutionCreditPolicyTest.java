package com.everyarrow.dittoe.pipelines.execution.credits;

import com.everyarrow.dittoe.pipelines.execution.PipelineExecutionStats;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PipelineExecutionCreditPolicyTest {
    private final PipelineExecutionCreditPolicy policy = new PipelineExecutionCreditPolicy();

    @Test
    void reservesMinimumCreditBeforeRun() {
        PipelineCreditRequest request = new PipelineCreditRequest(
                "daily-sync",
                "customer-1",
                "license-1",
                "install-1");

        assertEquals(1, policy.reservedCreditsFor(request));
    }

    @Test
    void chargesOnlyWrittenTargetRows() {
        assertEquals(0, policy.creditsForRows(0, 0));
        assertEquals(0, policy.creditsForRows(1, 0));
        assertEquals(0, policy.creditsForRows(999, 0));
        assertEquals(0, policy.creditsForRows(1_000, 0));
        assertEquals(0, policy.creditsForRows(1_001, 0));
        assertEquals(2, policy.creditsForRows(5, 1_001));
        assertEquals(1, policy.creditsForRows(1_000_000_000, 1_000));
        assertEquals(1_000_000, policy.creditsForRows(0, 1_000_000_000));
    }

    @Test
    void calculatesCreditsFromPipelineStats() {
        PipelineExecutionStats stats = new PipelineExecutionStats();
        stats.setRowsRead(500);
        stats.setRowsWritten(2_100);

        assertEquals(3, policy.creditsFor(stats));
    }

    @Test
    void usesConfiguredRatesWithoutOverflow() {
        var configured = new PipelineExecutionCreditPolicy(250);
        assertEquals(2, configured.creditsForRows(9_000, 251));
        assertEquals(Long.MAX_VALUE, new PipelineExecutionCreditPolicy(1).creditsForRows(0, Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE / 1_000 + 1, policy.creditsForRows(0, Long.MAX_VALUE));
        assertEquals("finance", PipelineExecutionCreditPolicy.SCHEMA_NAME);
        assertThrows(IllegalArgumentException.class, () -> new PipelineExecutionCreditPolicy(0));
    }

    @Test
    void rejectsInvalidInputs() {
        assertThrows(IllegalArgumentException.class, () -> policy.reservedCreditsFor(null));
        assertThrows(IllegalArgumentException.class, () -> policy.creditsFor(null));
        assertThrows(IllegalArgumentException.class, () -> policy.creditsForRows(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> policy.creditsForRows(0, -1));
        assertThrows(IllegalArgumentException.class, () -> new PipelineCreditRequest(" ", null, null, null));
    }
}
