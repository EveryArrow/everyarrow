package com.everyarrow.dittoe.swarm.runner.handler;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoundedDiagnosticTailTest {
    @Test
    void retainsOnlyTheMostRecentCharacters() {
        BoundedDiagnosticTail tail = new BoundedDiagnosticTail(12);

        tail.appendLine("first-line");
        tail.appendLine("last-line");

        assertEquals(12, tail.value().length());
        assertTrue(tail.value().endsWith("last-line" + System.lineSeparator()));
    }
}
