package com.everyarrow.dittoe.swarm.runner.worker;

public interface ScheduledWorker extends Runnable {
    String getWorkerName();  // To identify the worker
}
