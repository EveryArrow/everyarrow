package com.everyarrow.dittoe.utility;

import com.everyarrow.dittoe.pipelines.execution.PipelineExecutionStats;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import static org.junit.jupiter.api.Assertions.*;

class DataInsertionObserverTest {
    @Test
    void concurrentCommittedBatchesRetainEveryWrittenRow() throws Exception {
        var observer = new DataInsertionObserver();
        var stats = new PipelineExecutionStats();
        observer.setStats(stats);
        try (var workers = Executors.newFixedThreadPool(8)) {
            var completed = new ArrayList<Future<?>>();
            for (int worker = 0; worker < 8; worker++) {
                completed.add(workers.submit(() -> {
                    for (int batch = 0; batch < 500; batch++) observer.recordInserted(3);
                }));
            }
            for (var batch : completed) batch.get();
        }
        assertEquals(12_000, observer.getRowsWritten());
        assertEquals(12_000, stats.getRowsWritten());
    }

    @Test
    void invalidCountCannotEraseCompletedWrites() {
        var observer = new DataInsertionObserver();
        observer.recordInserted(5);
        assertThrows(IllegalArgumentException.class, () -> observer.recordInserted(-6));
        assertEquals(5, observer.getRowsWritten());
        assertTrue(observer.isRecordInserted());
    }

    @Test
    void noAffectedRowsDoesNotReportAWrite() {
        var observer = new DataInsertionObserver();
        observer.recordInserted(0);
        assertEquals(0, observer.getRowsWritten());
        assertFalse(observer.isRecordInserted());
    }
}
