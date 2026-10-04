package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonObject;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

public final class FoundryConnectionPolicy {
    private FoundryConnectionPolicy() {
    }

    public static void validateServerJson(JsonObject serverJson) {
        if (serverJson == null
                || !serverJson.has("connectionDetails")
                || !serverJson.get("connectionDetails").isJsonObject()) {
            return;
        }

        String host = optionalString(serverJson.getAsJsonObject("connectionDetails"), "host");
        if (host == null) {
            host = optionalString(serverJson.getAsJsonObject("connectionDetails"), "url");
        }
        validateHost(host);
    }

    public static void validateHost(String host) {
        String normalized = normalizeHost(host);
        if (normalized == null) {
            return;
        }
        if (isBlockedHostName(normalized)) {
            throw new IllegalArgumentException("Foundry connections cannot target local or metadata service hosts");
        }
        if (looksLikeAmbiguousAddressLiteral(normalized)) {
            throw new IllegalArgumentException("Foundry connections cannot target ambiguous address literals");
        }
        if (!looksLikeAddressLiteral(normalized)) {
            validateResolvedAddresses(normalized);
            return;
        }

        try {
            InetAddress address = InetAddress.getByName(normalized);
            if (isBlockedAddress(address)) {
                throw new IllegalArgumentException("Foundry connections cannot target local or metadata service hosts");
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception ignored) {
            // Non-literal hostnames are resolved by the target connector.
        }
    }

    private static void validateResolvedAddresses(String host) {
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (isBlockedAddress(address)) {
                    throw new IllegalArgumentException(
                            "Foundry connections cannot target local or metadata service hosts");
                }
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (UnknownHostException ignored) {
            // The connector will report an ordinary connection failure if the host cannot resolve.
        }
    }

    private static String normalizeHost(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        String trimmed = value.trim();
        try {
            URI uri = URI.create(normalizeUrlLikeValue(trimmed));
            if (uri.getHost() != null) {
                return stripIpv6Brackets(uri.getHost().toLowerCase(Locale.ROOT));
            }
        } catch (IllegalArgumentException ignored) {
            // Treat as a plain host below.
        }

        return stripIpv6Brackets(extractHostCandidate(trimmed).toLowerCase(Locale.ROOT));
    }

    private static String normalizeUrlLikeValue(String value) {
        if (value.regionMatches(true, 0, "jdbc:", 0, 5)) {
            return value.substring(5);
        }
        return value;
    }

    private static String extractHostCandidate(String value) {
        String candidate = normalizeUrlLikeValue(value);
        int authorityIndex = candidate.indexOf("//");
        if (authorityIndex >= 0) {
            candidate = candidate.substring(authorityIndex + 2);
        }
        int terminatorIndex = firstTerminatorIndex(candidate);
        if (terminatorIndex >= 0) {
            candidate = candidate.substring(0, terminatorIndex);
        }
        if (candidate.startsWith("[") && candidate.contains("]")) {
            return candidate.substring(0, candidate.indexOf(']') + 1);
        }
        int colonIndex = candidate.indexOf(':');
        if (colonIndex > 0 && candidate.indexOf(':', colonIndex + 1) < 0) {
            candidate = candidate.substring(0, colonIndex);
        }
        return candidate;
    }

    private static int firstTerminatorIndex(String value) {
        int first = -1;
        for (char terminator : new char[] {'/', '?', '#', ';'}) {
            int index = value.indexOf(terminator);
            if (index >= 0 && (first < 0 || index < first)) {
                first = index;
            }
        }
        return first;
    }

    private static String stripIpv6Brackets(String host) {
        if (host != null && host.startsWith("[") && host.endsWith("]")) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    private static boolean isBlockedHostName(String host) {
        return "localhost".equals(host)
                || host.endsWith(".localhost")
                || "metadata.google.internal".equals(host)
                || "169.254.169.254".equals(host);
    }

    private static boolean looksLikeAddressLiteral(String host) {
        return host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")
                || host.contains(":");
    }

    private static boolean looksLikeAmbiguousAddressLiteral(String host) {
        if (host.matches("\\d+")) {
            return true;
        }
        if (host.startsWith("0x")) {
            return true;
        }
        for (String part : host.split("\\.")) {
            if (part.startsWith("0x") || (part.length() > 1 && part.startsWith("0") && part.matches("\\d+"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCloudMetadataAddress(String hostAddress) {
        return "169.254.169.254".equals(hostAddress)
                || "0:0:0:0:0:ffff:a9fe:a9fe".equals(hostAddress)
                || "::ffff:169.254.169.254".equals(hostAddress);
    }

    private static boolean isBlockedAddress(InetAddress address) {
        return address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isMulticastAddress()
                || isCloudMetadataAddress(address.getHostAddress());
    }

    private static String optionalString(JsonObject object, String property) {
        if (object == null || !object.has(property) || object.get(property).isJsonNull()) {
            return null;
        }
        return object.get(property).getAsString();
    }
}
