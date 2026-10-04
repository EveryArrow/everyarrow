package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;

import java.nio.file.Path;

public final class FoundryActiveRegistryPolicy {
    public static final String ACTIVE_PLUGIN_PREFIX = "foundry-generated-";

    private FoundryActiveRegistryPolicy() {
    }

    public static Path resolvePluginDirectory(Path pluginsRoot, String projectId) {
        Path normalizedRoot = normalizeRoot(pluginsRoot);
        Path pluginDir = normalizedRoot.resolve(ACTIVE_PLUGIN_PREFIX + sanitizeFileSegment(projectId)).normalize();
        return requireContained(normalizedRoot, pluginDir, "active plugin directory");
    }

    public static Path resolveRegistryPath(Path pluginDir, String fileName) {
        Path normalizedPluginDir = normalizeRoot(pluginDir);
        Path registryPath = normalizedPluginDir.resolve(sanitizeRegistryFileName(fileName)).normalize();
        return requireContained(normalizedPluginDir, registryPath, "active registry file");
    }

    public static String sanitizeFileSegment(String value) {
        String normalized = value == null ? "generated" : value.trim().toLowerCase().replaceAll("[^a-z0-9_-]+", "-");
        normalized = normalized.replaceAll("-+", "-").replaceAll("^-+|-+$", "");
        return normalized.isBlank() ? "generated" : normalized;
    }

    private static String sanitizeRegistryFileName(String value) {
        String raw = value == null ? "" : value.trim().toLowerCase();
        if (!raw.endsWith(".json")) {
            throw new SecurityAccessDeniedException("Foundry generated registry file name is not allowed: " + raw);
        }
        String fileName = sanitizeFileSegment(raw.substring(0, raw.length() - ".json".length())) + ".json";
        if (!fileName.startsWith("service_registry") || !fileName.endsWith(".json")) {
            throw new SecurityAccessDeniedException("Foundry generated registry file name is not allowed: " + fileName);
        }
        return fileName;
    }

    private static Path normalizeRoot(Path root) {
        if (root == null) {
            throw new SecurityAccessDeniedException("Foundry generated registry root is required");
        }
        return root.toAbsolutePath().normalize();
    }

    private static Path requireContained(Path root, Path candidate, String label) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedCandidate = candidate.toAbsolutePath().normalize();
        if (!normalizedCandidate.startsWith(normalizedRoot)) {
            throw new SecurityAccessDeniedException("Foundry " + label + " escaped its managed root");
        }
        return normalizedCandidate;
    }
}
