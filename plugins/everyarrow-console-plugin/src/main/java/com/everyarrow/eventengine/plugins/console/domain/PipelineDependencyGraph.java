package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Validates and orders pipeline dependencies. A pipeline appears after every
 * pipeline it depends on.
 */
public final class PipelineDependencyGraph {
    private PipelineDependencyGraph() {
    }

    public static Plan plan(JsonArray pipelineMetadataList,
                            Map<String, List<String>> requestedDependencies) {
        Map<String, JsonObject> pipelinesByName = new LinkedHashMap<>();
        Map<String, Integer> originalOrder = new HashMap<>();
        for (JsonElement element : pipelineMetadataList) {
            JsonObject pipeline = element.getAsJsonObject();
            String name = requiredPipelineName(pipeline);
            if (pipelinesByName.putIfAbsent(name, pipeline) != null) {
                throw new IllegalArgumentException("Duplicate pipeline name: " + name);
            }
            originalOrder.put(name, originalOrder.size());
        }

        Map<String, List<String>> dependencies = normalizeDependencies(
                pipelinesByName.keySet(), requestedDependencies);
        Map<String, Integer> remainingDependencies = new LinkedHashMap<>();
        Map<String, List<String>> dependents = new LinkedHashMap<>();
        pipelinesByName.keySet().forEach(name -> {
            remainingDependencies.put(name, dependencies.get(name).size());
            dependents.put(name, new ArrayList<>());
        });
        dependencies.forEach((pipeline, requiredPipelines) ->
                requiredPipelines.forEach(required -> dependents.get(required).add(pipeline)));

        PriorityQueue<String> ready = new PriorityQueue<>(Comparator.comparingInt(originalOrder::get));
        remainingDependencies.forEach((name, count) -> {
            if (count == 0) {
                ready.add(name);
            }
        });

        List<String> executionOrder = new ArrayList<>(pipelinesByName.size());
        while (!ready.isEmpty()) {
            String next = ready.remove();
            executionOrder.add(next);
            for (String dependent : dependents.get(next)) {
                int remaining = remainingDependencies.compute(
                        dependent, (ignored, count) -> count == null ? 0 : count - 1);
                if (remaining == 0) {
                    ready.add(dependent);
                }
            }
        }

        if (executionOrder.size() != pipelinesByName.size()) {
            List<String> cycleMembers = remainingDependencies.entrySet().stream()
                    .filter(entry -> entry.getValue() > 0)
                    .map(Map.Entry::getKey)
                    .sorted(Comparator.comparingInt(originalOrder::get))
                    .toList();
            throw new IllegalArgumentException(
                    "Foreign-key dependency cycle prevents a safe execution order: "
                            + String.join(" -> ", cycleMembers));
        }

        JsonArray orderedPipelines = new JsonArray();
        executionOrder.forEach(name -> orderedPipelines.add(pipelinesByName.get(name)));
        return new Plan(executionOrder, dependencies, orderedPipelines);
    }

    private static Map<String, List<String>> normalizeDependencies(
            Set<String> pipelineNames,
            Map<String, List<String>> requestedDependencies) {
        Map<String, List<String>> normalized = new LinkedHashMap<>();
        for (String pipelineName : pipelineNames) {
            LinkedHashSet<String> uniqueDependencies = new LinkedHashSet<>();
            List<String> values = requestedDependencies == null
                    ? List.of()
                    : requestedDependencies.getOrDefault(pipelineName, List.of());
            for (String dependency : values) {
                if (dependency == null || dependency.isBlank()) {
                    continue;
                }
                if (!pipelineNames.contains(dependency)) {
                    throw new IllegalArgumentException(
                            "Pipeline '" + pipelineName + "' depends on unknown pipeline '" + dependency + "'");
                }
                if (pipelineName.equals(dependency)) {
                    throw new IllegalArgumentException(
                            "Pipeline '" + pipelineName + "' cannot depend on itself");
                }
                uniqueDependencies.add(dependency);
            }
            normalized.put(pipelineName, List.copyOf(uniqueDependencies));
        }
        return normalized;
    }

    private static String requiredPipelineName(JsonObject pipeline) {
        if (pipeline == null
                || !pipeline.has("shortName")
                || pipeline.get("shortName").isJsonNull()
                || pipeline.get("shortName").getAsString().isBlank()) {
            throw new IllegalArgumentException("Every pipeline must have a non-empty shortName");
        }
        return pipeline.get("shortName").getAsString();
    }

    public record Plan(
            List<String> executionOrder,
            Map<String, List<String>> dependencies,
            JsonArray orderedPipelines) {
    }
}
