package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonObject;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Run only against an isolated fixture containing migrations 80 and 82. */
@EnabledIfEnvironmentVariable(named = "EA_WIZARD_TEST_JDBC", matches = ".+")
class WizardOperationRepositoryTest {
    private Connection connection() throws Exception {
        return DriverManager.getConnection(System.getenv("EA_WIZARD_TEST_JDBC"), "postgres", "");
    }
    private WizardOperationRepository repository() { return new WizardOperationRepository(this::connection); }
    private String id() { return UUID.randomUUID().toString(); }

    @Test
    void discoveryReportsUnknownTotalAndCustomerScopedMessagesWithoutLeakingCatalogs() throws Exception {
        String customer = id(), request = id();
        repository().begin(customer, request, "DISCOVERY", new JsonObject(), 1);
        repository().discoveryProgress(customer, request, "Reading table metadata: sales.Orders", 12);
        repository().discoveryProgress(id(), request, "Another customer", 99);
        JsonObject status = repository().read(customer, request);
        assertEquals(12, status.get("discoveredCount").getAsInt());
        assertEquals("Reading table metadata: sales.Orders", status.get("message").getAsString());
        assertFalse(status.has("totalSteps"));
        assertFalse(status.has("currentStep"));
        assertThrows(IllegalArgumentException.class, () -> repository().read(id(), request));
        JsonObject result = WizardOperationRepository.completion(request, true, null);
        result.addProperty("discoveredCount", 20);
        result.add("discovery", new JsonObject());
        repository().finish(customer, request, result);
        repository().discoveryProgress(customer, request, "Late progress", 21);
        assertEquals(result, repository().read(customer, request));
    }

    @Test
    void duplicateIdentityDoesNotAdmitAnotherWorkerAndRejectsChangedInput() throws Exception {
        String customer = id(), request = id();
        JsonObject input = new JsonObject();
        assertTrue(repository().begin(customer, request, "SAVE", input, 3));
        assertFalse(repository().begin(customer, request, "SAVE", input, 3));
        input.addProperty("changed", true);
        assertThrows(IllegalArgumentException.class, () -> repository().begin(customer, request, "SAVE", input, 3));
        assertThrows(IllegalArgumentException.class, () -> repository().read(id(), request));
    }

    @Test
    void completionSurvivesRepositoryReplacementAndCannotBeOverwrittenByNotificationFailure() throws Exception {
        String customer = id(), request = id(), group = id();
        repository().begin(customer, request, "SAVE", new JsonObject(), 3);
        repository().progress(customer, request, 1);
        assertEquals(1, repository().read(customer, request).get("currentStep").getAsInt());
        repository().finish(customer, request, WizardOperationRepository.completion(request, true, group));
        repository().finish(customer, request, WizardOperationRepository.completion(request, false, null));
        JsonObject result = repository().read(customer, request);
        assertTrue(result.get("success").getAsBoolean());
        assertEquals(group, result.get("pipelineMetadataGroupId").getAsString());
    }

    @Test
    void receiptParticipatesInCallersTransactionWithoutCommittingIt() throws Exception {
        String customer = id(), request = id();
        repository().begin(customer, request, "SAVE", new JsonObject(), 3);
        try (Connection transaction = connection()) {
            transaction.setAutoCommit(false);
            assertEquals(1, WizardOperationRepository.finish(transaction, customer, request,
                    WizardOperationRepository.completion(request, true, id())));
            transaction.rollback();
        }
        assertFalse(repository().read(customer, request).get("completed").getAsBoolean());
        try (Connection transaction = connection()) {
            transaction.setAutoCommit(false);
            WizardOperationRepository.finish(transaction, customer, request,
                    WizardOperationRepository.completion(request, true, id()));
            transaction.commit();
        }
        assertTrue(repository().read(customer, request).get("completed").getAsBoolean());
    }

    @Test
    void oldPendingWorkIsUnknownAndNeverReadmitted() throws Exception {
        String customer = id(), request = id();
        repository().begin(customer, request, "SAVE", new JsonObject(), 3);
        try (Connection connection = connection(); var update = connection.prepareStatement(
                "UPDATE pipeline.wizard_operation SET updated_at=now()-interval '11 minutes' WHERE customer_id=?::uuid")) {
            update.setString(1, customer);
            update.executeUpdate();
        }
        JsonObject status = repository().read(customer, request);
        assertTrue(status.get("interrupted").getAsBoolean());
        assertFalse(status.get("completed").getAsBoolean());
        assertFalse(repository().begin(customer, request, "SAVE", new JsonObject(), 3));
    }
}
