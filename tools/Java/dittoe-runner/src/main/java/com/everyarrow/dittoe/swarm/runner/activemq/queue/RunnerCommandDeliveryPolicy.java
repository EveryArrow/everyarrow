package com.everyarrow.dittoe.swarm.runner.activemq.queue;

final class RunnerCommandDeliveryPolicy {
    enum Disposition {
        RETRY,
        DISCARD_POISON
    }

    private RunnerCommandDeliveryPolicy() {
    }

    static Disposition disposition(int deliveryCount, int maximumDeliveries) {
        if (maximumDeliveries < 1) {
            throw new IllegalArgumentException("maximumDeliveries must be positive");
        }
        return Math.max(1, deliveryCount) >= maximumDeliveries
                ? Disposition.DISCARD_POISON
                : Disposition.RETRY;
    }
}
