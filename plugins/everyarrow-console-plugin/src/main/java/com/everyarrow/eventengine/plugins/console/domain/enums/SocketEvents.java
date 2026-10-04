package com.everyarrow.eventengine.plugins.console.domain.enums;

// Maybe have distinction for send and receive types?
public enum SocketEvents {
    authentication("authentication"),
    notification("notification"),
    fetch_pipeline_logs("pipeline:logs:monitor"),
    on_logs_received("pipeline:logs:received"),
    on_pipeline_status_update("pipeline:status:update"),
    monitor_pipeline_group_status("pipeline:group:status:monitor"),
    on_pipeline_group_status_update("pipeline:group:status:update"),
    on_error_count_update("pipeline:error:count:update"),
    monitor_setup_orchestration("setup:orchestration:monitor"),
    on_setup_orchestration_update("setup:orchestration:update");

    private final String name;

    SocketEvents(String eventName) {
        this.name = eventName;
    }

    public String eventName() {
        return this.name;
    }
}
