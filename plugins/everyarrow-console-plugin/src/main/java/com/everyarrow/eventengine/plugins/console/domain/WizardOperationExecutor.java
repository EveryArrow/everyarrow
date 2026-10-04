package com.everyarrow.eventengine.plugins.console.domain;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Shared bounded capacity for read-only wizard review and catalog discovery. */
final class WizardOperationExecutor {
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), runnable -> {
                Thread thread = new Thread(runnable, "dittoe-wizard-operation");
                thread.setDaemon(true);
                thread.setContextClassLoader(WizardOperationExecutor.class.getClassLoader());
                return thread;
            });
    private WizardOperationExecutor() { }
    static void execute(Runnable operation) { WORKERS.execute(operation); }
}
