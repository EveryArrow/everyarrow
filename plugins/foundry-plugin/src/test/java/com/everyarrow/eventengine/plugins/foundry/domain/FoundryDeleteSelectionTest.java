package com.everyarrow.eventengine.plugins.foundry.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryDeleteSelectionTest {
    @Test
    void rejectsBothDeleteModesAfterNormalizingTheRequest() {
        assertThrows(IllegalArgumentException.class, () ->
                FoundrySqlFunctionGenerator.normalizeRequestedFunctions(List.of("delete", "hard_delete")));
        assertThrows(IllegalArgumentException.class, () ->
                FoundrySqlFunctionGenerator.normalizeRequestedFunctions(List.of(" HARD_DELETE ", "Delete")));
    }

    @Test
    void permitsEitherModeAlongsideReadActions() {
        assertEquals(List.of("delete", "select_all"),
                FoundrySqlFunctionGenerator.normalizeRequestedFunctions(List.of("delete", "select_all")));
        assertEquals(List.of("hard_delete", "select_all"),
                FoundrySqlFunctionGenerator.normalizeRequestedFunctions(List.of("hard_delete", "select_all")));
    }
}
