package com.everyarrow.eventengine.plugins.console.domain.logs;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;

import java.nio.file.Path;
import java.util.Locale;

public final class PipelineLogPathPolicy {
    private PipelineLogPathPolicy() {
    }

    public static Path resolveUnder(Path root, String... segments) {
        Path normalizedRoot = normalizeRoot(root);
        Path resolved = normalizedRoot;
        if (segments != null) {
            for (String segment : segments) {
                resolved = resolved.resolve(safeSegment(segment));
            }
        }
        return requireContained(normalizedRoot, resolved);
    }

    public static Path resolveChild(Path root, String segment) {
        return resolveUnder(root, segment);
    }

    public static Path requireContained(Path root, Path candidate) {
        Path normalizedRoot = normalizeRoot(root);
        Path normalizedCandidate = candidate == null ? null : candidate.toAbsolutePath().normalize();
        if (normalizedCandidate == null || !normalizedCandidate.startsWith(normalizedRoot)) {
            throw new SecurityAccessDeniedException("Pipeline log path escaped customer root");
        }
        return normalizedCandidate;
    }

    public static boolean isContained(Path root, Path candidate) {
        try {
            requireContained(root, candidate);
            return true;
        } catch (SecurityAccessDeniedException ignored) {
            return false;
        }
    }

    public static boolean isSafeSegment(String segment) {
        try {
            safeSegment(segment);
            return true;
        } catch (SecurityAccessDeniedException ignored) {
            return false;
        }
    }

    public static String safeSegment(String segment) {
        if (segment == null || segment.isBlank()) {
            throw new SecurityAccessDeniedException("Pipeline log path segment is required");
        }
        String value = segment.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if (value.equals(".")
                || value.equals("..")
                || value.contains("..")
                || value.contains("/")
                || value.contains("\\")
                || value.indexOf('\0') >= 0
                || lower.contains("%2f")
                || lower.contains("%5c")
                || value.matches("^[A-Za-z]:.*")) {
            throw new SecurityAccessDeniedException("Unsafe pipeline log path segment: " + value);
        }
        return value;
    }

    private static Path normalizeRoot(Path root) {
        if (root == null) {
            throw new SecurityAccessDeniedException("Pipeline log root is required");
        }
        return root.toAbsolutePath().normalize();
    }
}
