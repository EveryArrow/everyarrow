package com.everyarrow.eventengine.plugins.console.processors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExecutionStatusContractTest {

    @TempDir
    Path tempDir;

    @Test
    void normalizesLegacyAliasesAtTheBoundary() {
        assertEquals("PROVISIONING", ConsoleDispatchHandler.normalizeExecutionStatus("waiting"));
        assertEquals("RUNNING", ConsoleDispatchHandler.normalizeExecutionStatus("in_progress"));
        assertEquals("RUNNING", ConsoleDispatchHandler.normalizeExecutionStatus("heartbeat"));
        assertEquals("SUCCESSFUL", ConsoleDispatchHandler.normalizeExecutionStatus("completed"));
        assertEquals("FAILED", ConsoleDispatchHandler.normalizeExecutionStatus("error"));
    }

    @Test
    void activeChildrenKeepTheGroupActive() {
        assertEquals(
                "RUNNING",
                ConsoleDispatchHandler.deriveExecutionGroupStatus(List.of("SUCCESSFUL", "RUNNING", "PENDING")));
        assertEquals(
                "PROVISIONING",
                ConsoleDispatchHandler.deriveExecutionGroupStatus(List.of("SUCCESSFUL", "PROVISIONING", "PENDING")));
    }

    @Test
    void mixedTerminalResultsCompleteWithErrors() {
        assertEquals(
                "COMPLETED_WITH_ERRORS",
                ConsoleDispatchHandler.deriveExecutionGroupStatus(List.of("SUCCESSFUL", "FAILED")));
        assertEquals(
                "COMPLETED_WITH_ERRORS",
                ConsoleDispatchHandler.deriveExecutionGroupStatus(List.of("SUCCESSFUL", "TIMED_OUT")));
        assertEquals("SUCCESSFUL", ConsoleDispatchHandler.deriveExecutionGroupStatus(List.of("SUCCESSFUL")));
    }

    @Test
    void summarizesEnforcedCapabilityDecisions() {
        JsonObject allowed = item("allowed", true);
        JsonObject denied = item("denied", false);
        JsonArray items = new JsonArray();
        items.add(allowed);
        items.add(denied);
        JsonObject zone = new JsonObject();
        zone.add("console_zone_objects", items);
        JsonArray zones = new JsonArray();
        zones.add(zone);

        JsonObject audit = ConsoleDispatchHandler.summarizeAuthorizationAudit(zones, "principal-id");

        assertTrue(audit.get("enforced").getAsBoolean());
        assertEquals("enforced", audit.get("mode").getAsString());
        assertEquals(2, audit.get("total_items").getAsInt());
        assertEquals(1, audit.get("allowed_items").getAsInt());
        assertEquals(1, audit.get("denied_items").getAsInt());
    }

    @Test
    void resolvesRunnerSummaryBesideTheExecutionDirectory() throws Exception {
        Path executionDirectory = Files.createDirectories(tempDir.resolve("run-id"));
        Path summary = tempDir.resolve("summary.json");
        Files.writeString(summary, "{}");

        assertEquals(summary, ConsoleDispatchHandler.resolveExecutionSummaryPath(executionDirectory));
    }

    @Test
    void treatsExactRunnerLogCountersAsReportedFacts() {
        JsonObject summary = ConsoleDispatchHandler.parseLegacyExecutionSummary(
                "Execution summary for pipeline -> rowsRead=3, rowsWritten=3, errorRows=0");

        assertEquals(3, summary.getAsJsonObject("statistics").get("rowsRead").getAsInt());
        assertEquals("reported", summary.getAsJsonObject("provenance").get("rowsRead").getAsString());
        assertEquals("reported", summary.getAsJsonObject("provenance").get("rowsWritten").getAsString());
        assertEquals("reported", summary.getAsJsonObject("provenance").get("errorRowCount").getAsString());
    }

    private JsonObject item(String id, boolean allowed) {
        JsonObject audit = new JsonObject();
        audit.addProperty("allowed", allowed);
        JsonObject item = new JsonObject();
        item.addProperty("id", id);
        item.add("authorization_audit", audit);
        return item;
    }

    @Test
    void legacySummaryReadsOnlyBoundedTail() throws Exception {
        Path log = tempDir.resolve("large.log");
        Files.writeString(log, "old output\n".repeat(100000)
                + "Execution summary for pipeline -> rowsRead=3, rowsWritten=3, errorRows=0\n");
        String tail = ConsoleDispatchHandler.readUtf8Tail(log, 256 * 1024);
        org.junit.jupiter.api.Assertions.assertTrue(tail.length() <= 256 * 1024);
        assertEquals(3, ConsoleDispatchHandler.parseLegacyExecutionSummary(tail)
                .getAsJsonObject("statistics").get("rowsRead").getAsInt());
    }
}
