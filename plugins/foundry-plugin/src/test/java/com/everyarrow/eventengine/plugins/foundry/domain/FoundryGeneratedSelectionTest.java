package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FoundryGeneratedSelectionTest {
    @Test
    void excludesDeselectedActionsOverlappingTablePrefixesAndOtherSchemas() {
        var selected = service("sales", "order_select_one");
        var discovered = List.of(selected, service("sales", "order_delete"),
                service("sales", "order_line_select_one"), service("other", "order_select_one"));
        assertEquals(List.of(selected), FoundryDbScanner.selectGeneratedFunctions(discovered,
                Set.of("sales.order_select_one")));
        assertEquals(List.of(), FoundryDbScanner.selectGeneratedFunctions(discovered, Set.of()));
    }

    @Test
    void rejectsMissingOrOverloadedGeneratedFunctionsInsteadOfPublishingAPartialSet() {
        var selected = service("sales", "order_select_one");
        assertThrows(IllegalStateException.class, () -> FoundryDbScanner.selectGeneratedFunctions(
                List.of(selected), Set.of("sales.order_select_one", "sales.order_count")));
        assertThrows(IllegalStateException.class, () -> FoundryDbScanner.selectGeneratedFunctions(
                List.of(selected, selected), Set.of("sales.order_select_one")));
    }

    private static DbDiscoveredService service(String schema, String function) {
        return new DbDiscoveredService("test", schema, function, schema + "." + function,
                "GET", "/" + function, "", "", "json", null);
    }
}
