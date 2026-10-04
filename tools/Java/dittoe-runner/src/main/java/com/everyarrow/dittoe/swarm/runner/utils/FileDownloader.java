package com.everyarrow.dittoe.swarm.runner.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

public class FileDownloader {
    private static final Logger logger = LoggerFactory.getLogger(FileDownloader.class);

    /**
     * Sends a POST request to the API to download a file and writes the response
     * (expected to be an octet-stream) to the specified destination.
     *
     * @param destination the local file path where the file should be saved
     * @throws IOException          if an I/O error occurs when writing the file
     * @throws InterruptedException if the operation is interrupted
     */
    public static void downloadFile(String fileName, Path destination)
            throws IOException, InterruptedException {

        // Create a new HttpClient
        try (HttpClient client = HttpClient.newHttpClient()) {
            String jsonPayload = """
                    {
                        "queryType": "get_file",
                        "params": {
                            "file": "%s"
                        }
                    }
                    """.formatted(fileName);

            // Build the HttpRequest with the desired headers and JSON body.
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ConfigUtils.getConfig().getMetadataRepositoryUri()))
                    .header("Accept", "application/octet-stream")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                    .build();

            // Send the request and handle the response as an InputStream.
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());

            // Check the status code before processing the response.
            if (response.statusCode() == 200) {
                // Stream the response body (the file data) to the destination file.
                try (InputStream in = response.body()) {
                    Files.copy(in, destination);
                }
                logger.info("File downloaded successfully to: {}", destination.toAbsolutePath());
            } else {
                throw new RuntimeException("Failed to download file, HTTP status code: " + response.statusCode());
            }
        }
    }
}
