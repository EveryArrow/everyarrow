package com.everyarrow.dittoe.swarm.runner;

import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PipelineContextFilterTest {
    @Test
    void deniesEventsUntilPipelineLogDirectoryIsPresent() {
        PipelineContextFilter filter = PipelineContextFilter.createFilter(
                Filter.Result.NEUTRAL,
                Filter.Result.DENY);

        assertEquals(Filter.Result.DENY, filter.filter(Log4jLogEvent.newBuilder().build()));

        SortedArrayStringMap contextData = new SortedArrayStringMap();
        contextData.putValue("logDirectory", "pipeline-runtime-directory");
        assertEquals(
                Filter.Result.NEUTRAL,
                filter.filter(Log4jLogEvent.newBuilder().setContextData(contextData).build()));
    }
}
