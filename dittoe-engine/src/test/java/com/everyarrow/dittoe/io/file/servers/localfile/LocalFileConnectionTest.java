package com.everyarrow.dittoe.io.file.servers.localfile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class LocalFileConnectionTest {
    @TempDir Path directory;

    @Test
    void testsExistingDirectoryWithoutWriting() throws Exception {
        try (LocalFileServer server = new LocalFileServer(true)) {
            server.setConnectionDetails(Map.of("path", directory.toString()));
            assertDoesNotThrow(server::testConnection);
            try (var entries = Files.list(directory)) { assertEquals(0, entries.count()); }
        }
    }

    @Test
    void rejectsMissingDirectoryAndRegularFile() throws Exception {
        try (LocalFileServer server = new LocalFileServer(true)) {
            server.setConnectionDetails(Map.of("path", directory.resolve("missing").toString()));
            assertThrows(IllegalStateException.class, server::testConnection);
            assertFalse(Files.exists(directory.resolve("missing")));
            Path file = Files.createFile(directory.resolve("file"));
            server.setConnectionDetails(Map.of("path", file.toString()));
            assertThrows(IllegalStateException.class, server::testConnection);
            server.setConnectionDetails(Map.of());
            assertThrows(IllegalStateException.class, server::testConnection);
        }
    }
}
