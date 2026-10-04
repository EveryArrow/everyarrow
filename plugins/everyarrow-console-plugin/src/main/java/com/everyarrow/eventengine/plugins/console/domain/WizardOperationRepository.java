package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.utilities.db.ConnectionPool;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.sql.Connection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** Customer-scoped receipts and projected catalog results; no drafts or credentials. */
public final class WizardOperationRepository {
    @FunctionalInterface
    interface Connections { Connection open() throws Exception; }
    private final Connections connections;

    public WizardOperationRepository() { this(ConnectionPool::getPostgresConnection); }
    WizardOperationRepository(Connections connections) { this.connections = connections; }

    public boolean begin(String customer, String request, String kind, JsonObject draft, int total) throws Exception {
        UUID.fromString(customer);
        UUID.fromString(request);
        String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(draft.toString().getBytes(StandardCharsets.UTF_8)));
        try (Connection connection = connections.open()) {
            try (var insert = connection.prepareStatement("""
                    INSERT INTO pipeline.wizard_operation(customer_id,request_id,fingerprint,kind,total_steps)
                    VALUES (?::uuid,?::uuid,?,?,?) ON CONFLICT DO NOTHING
                    """)) {
                insert.setString(1, customer); insert.setString(2, request);
                insert.setString(3, fingerprint); insert.setString(4, kind); insert.setInt(5, total);
                if (insert.executeUpdate() == 1) return true;
            }
            try (var select = connection.prepareStatement("""
                    SELECT fingerprint,kind FROM pipeline.wizard_operation
                    WHERE customer_id=?::uuid AND request_id=?::uuid
                    """)) {
                select.setString(1, customer); select.setString(2, request);
                try (var row = select.executeQuery()) {
                    if (!row.next() || !fingerprint.equals(row.getString(1)) || !kind.equals(row.getString(2)))
                        throw new IllegalArgumentException("Request ID already belongs to a different wizard operation");
                }
            }
            return false;
        }
    }

    public JsonObject read(String customer, String request) throws Exception {
        UUID.fromString(customer); UUID.fromString(request);
        try (Connection connection = connections.open();
             var select = connection.prepareStatement("""
                     SELECT result,completed_steps,total_steps,updated_at < now()-interval '10 minutes' AS interrupted,kind,progress_message
                     FROM pipeline.wizard_operation WHERE customer_id=?::uuid AND request_id=?::uuid
                     """)) {
            select.setString(1, customer); select.setString(2, request);
            try (var row = select.executeQuery()) {
                if (!row.next()) throw new IllegalArgumentException("Wizard status unavailable; do not resubmit automatically");
                if (row.getString(1) != null) return JsonParser.parseString(row.getString(1)).getAsJsonObject();
                JsonObject status = new JsonObject();
                status.addProperty("requestId", request);
                status.addProperty("completed", false);
                boolean discovery = "DISCOVERY".equals(row.getString(5));
                if (discovery) status.addProperty("discoveredCount", row.getInt(2));
                else {
                    status.addProperty("currentStep", row.getInt(2));
                    status.addProperty("totalSteps", row.getInt(3));
                }
                status.addProperty("message", row.getBoolean(4)
                        ? "No recent progress. Work may be interrupted; do not submit again."
                        : discovery ? (row.getString(6) == null ? "Waiting for catalog discovery" : row.getString(6))
                        : progressMessage(row.getString(5), row.getInt(2), row.getInt(3)));
                status.addProperty("interrupted", row.getBoolean(4));
                return status;
            }
        }
    }

    public void progress(String customer, String request, int count) throws Exception {
        try (Connection connection = connections.open();
             var update = connection.prepareStatement("""
                     UPDATE pipeline.wizard_operation SET completed_steps=GREATEST(completed_steps,?),updated_at=now()
                     WHERE customer_id=?::uuid AND request_id=?::uuid AND result IS NULL
                     """)) {
            update.setInt(1,count); update.setString(2,customer); update.setString(3,request); update.executeUpdate();
        }
    }

    public void discoveryProgress(String customer, String request, String message, int count) throws Exception {
        if (message == null || count < 0) throw new IllegalArgumentException("Invalid discovery progress");
        try (Connection connection = connections.open();
             var update = connection.prepareStatement("""
                     UPDATE pipeline.wizard_operation
                     SET completed_steps=GREATEST(completed_steps,?),progress_message=?,updated_at=now()
                     WHERE customer_id=?::uuid AND request_id=?::uuid AND kind='DISCOVERY' AND result IS NULL
                     """)) {
            update.setInt(1, count); update.setString(2, message.substring(0, Math.min(message.length(), 1024)));
            update.setString(3, customer); update.setString(4, request); update.executeUpdate();
        }
    }

    static String progressMessage(String kind, int completed, int total) {
        if ("REVIEW".equals(kind)) return completed >= total - 1
                ? "Resolving pipeline dependencies and finalizing review"
                : "Validating pipeline " + (completed + 1) + " of " + (total - 1);
        if (completed >= total - 1) return "Committing orchestration and pipeline metadata — waiting for database confirmation";
        if (completed >= total - 2) return "Creating monitoring group and jobs — no pipelines have started";
        return "Validating pipeline " + (completed + 1) + " of " + (total - 2) + ": resources, fields and target mappings";
    }

    public void finish(String customer, String request, JsonObject result) throws Exception {
        try (Connection connection = connections.open()) {
            finish(connection, customer, request, result);
        }
    }

    public static int finish(Connection connection, String customer, String request, JsonObject result) throws Exception {
        try (var update = connection.prepareStatement("""
                UPDATE pipeline.wizard_operation SET result=?::jsonb,
                    completed_steps=CASE WHEN kind='DISCOVERY' THEN completed_steps ELSE total_steps END,updated_at=now()
                WHERE customer_id=?::uuid AND request_id=?::uuid AND result IS NULL
                """)) {
            update.setString(1,result.toString()); update.setString(2,customer); update.setString(3,request);
            return update.executeUpdate();
        }
    }

    public static JsonObject completion(String request, boolean success, String group) {
        JsonObject result = new JsonObject();
        result.addProperty("requestId",request); result.addProperty("completed",true);
        result.addProperty("success",success);
        result.addProperty("message",success ? "Saved — not running" : "Wizard operation failed; review server diagnostics before retrying");
        if (group != null) result.addProperty("pipelineMetadataGroupId",group);
        return result;
    }
}
