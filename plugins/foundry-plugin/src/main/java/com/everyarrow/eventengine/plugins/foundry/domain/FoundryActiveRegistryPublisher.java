package com.everyarrow.eventengine.plugins.foundry.domain;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Publishes a managed registry and restores its previous files after a recoverable failure. */
public final class FoundryActiveRegistryPublisher {
    private FoundryActiveRegistryPublisher() { }

    @FunctionalInterface
    public interface RegistryReloader {
        void reload(Path path) throws Exception;
    }

    @FunctionalInterface
    public interface ActivationCommit {
        void commit() throws Exception;
    }

    public static void publish(Path target, String content, List<Path> managedFiles,
            RegistryReloader reloader) throws Exception {
        publish(target, content, managedFiles, reloader, () -> { });
    }

    public static void publish(Path target, String content, List<Path> managedFiles,
            RegistryReloader reloader, ActivationCommit activationCommit) throws Exception {
        Map<Path, byte[]> previous = new LinkedHashMap<>();
        for (Path path : managedFiles) previous.put(path, Files.readAllBytes(path));
        if (Files.exists(target) && !previous.containsKey(target)) previous.put(target, Files.readAllBytes(target));
        try {
            for (Path path : previous.keySet()) {
                if (!path.equals(target)) {
                    Files.writeString(path, "[]", StandardCharsets.UTF_8);
                    reloader.reload(path);
                    Files.delete(path);
                }
            }
            Files.writeString(target, content, StandardCharsets.UTF_8);
            reloader.reload(target);
            // Keep metadata activation inside the same recoverable publication boundary.
            // If it fails after reload, restore the previously active files and routes.
            activationCommit.commit();
        } catch (Exception failure) {
            if (!previous.containsKey(target)) {
                try {
                    Files.writeString(target, "[]", StandardCharsets.UTF_8);
                    reloader.reload(target);
                    Files.delete(target);
                } catch (Exception rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            // Restore every file before attempting any reload, so a reload failure does not
            // prevent other previous files from being available to the next restart.
            for (var entry : previous.entrySet()) {
                try { Files.write(entry.getKey(), entry.getValue()); }
                catch (Exception rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            }
            for (Path path : previous.keySet()) {
                try { reloader.reload(path); }
                catch (Exception rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            }
            throw failure;
        }
    }
}
