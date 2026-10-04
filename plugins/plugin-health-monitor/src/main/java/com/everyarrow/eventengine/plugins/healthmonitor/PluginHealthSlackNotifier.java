package com.everyarrow.eventengine.plugins.healthmonitor;

import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

interface PluginHealthSlackNotifier {

    void send(String text) throws Exception;

    final class WebhookNotifier implements PluginHealthSlackNotifier {

        private static final HttpClient HTTP_CLIENT = HttpClient.newHttpClient();

        private final URI webhookUri;

        WebhookNotifier(String webhookUrl) {
            this.webhookUri = URI.create(webhookUrl.trim());
        }

        @Override
        public void send(String text) throws Exception {
            JsonObject payload = new JsonObject();
            payload.addProperty("text", text);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(webhookUri)
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException(
                        "Slack webhook returned status " + response.statusCode() + ": " + response.body());
            }
        }
    }
}
