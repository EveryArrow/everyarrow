package com.everyarrow.dittoe.swarm.runner;

import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.config.Node;
import org.apache.logging.log4j.core.config.plugins.Plugin;
import org.apache.logging.log4j.core.config.plugins.PluginAttribute;
import org.apache.logging.log4j.core.config.plugins.PluginFactory;
import org.apache.logging.log4j.core.filter.AbstractFilter;

/**
 * Keeps runner lifecycle and queue messages out of pipeline-scoped files until
 * a pipeline execution has installed its validated log directory context.
 */
@Plugin(
        name = "PipelineContextFilter",
        category = Node.CATEGORY,
        elementType = Filter.ELEMENT_TYPE,
        printObject = true)
public final class PipelineContextFilter extends AbstractFilter {
    private static final String LOG_DIRECTORY_KEY = "logDirectory";

    private PipelineContextFilter(Result onMatch, Result onMismatch) {
        super(onMatch, onMismatch);
    }

    @PluginFactory
    public static PipelineContextFilter createFilter(
            @PluginAttribute(value = "onMatch", defaultString = "NEUTRAL") Result onMatch,
            @PluginAttribute(value = "onMismatch", defaultString = "DENY") Result onMismatch) {
        return new PipelineContextFilter(onMatch, onMismatch);
    }

    @Override
    public Result filter(LogEvent event) {
        if (event != null && event.getContextData().containsKey(LOG_DIRECTORY_KEY)) {
            return onMatch;
        }
        return onMismatch;
    }
}
