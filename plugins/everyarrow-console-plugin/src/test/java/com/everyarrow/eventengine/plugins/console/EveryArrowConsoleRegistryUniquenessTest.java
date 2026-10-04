package com.everyarrow.eventengine.plugins.console;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

class EveryArrowConsoleRegistryUniquenessTest {

    private static final String RESOURCE_ROOT = "META-INF/everyarrow/everyarrow-console/";
    private static final List<String> REGISTRY_RESOURCES = List.of(
            "everyarrow-console.json",
            "everyarrow-development-public.json",
            "everyarrow-development-tap.json",
            "everyarrow-pipeline.json"
    );

    @Test
    void serviceTypesAreOwnedByOnlyOnePackagedRegistryResource() throws Exception {
        Map<String, String> ownerByServiceType = new LinkedHashMap<>();

        for (String resourceName : REGISTRY_RESOURCES) {
            var resource = getClass().getClassLoader().getResourceAsStream(RESOURCE_ROOT + resourceName);
            assertNotNull(resource, "Missing registry resource " + resourceName);

            try (resource; var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
                JsonObject registry = JsonParser.parseReader(reader).getAsJsonObject();
                JsonArray services = registry.getAsJsonArray("services");
                if (services == null) {
                    continue;
                }

                for (JsonElement serviceElement : services) {
                    String serviceType = serviceElement.getAsJsonObject().get("serviceType").getAsString();
                    String previousOwner = ownerByServiceType.putIfAbsent(serviceType, resourceName);
                    if (previousOwner != null) {
                        fail("Duplicate serviceType '" + serviceType + "' in "
                                + previousOwner + " and " + resourceName);
                    }
                }
            }
        }
    }
}
