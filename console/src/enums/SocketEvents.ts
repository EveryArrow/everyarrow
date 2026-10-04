export enum SocketEvents {
  connect = 'connect',
  authentication = 'authentication',
  notification = 'notification',
  monitor_pipeline_logs = 'pipeline:logs:monitor',
  on_logs_received = 'pipeline:logs:received',
  on_pipeline_status_update = 'pipeline:status:update',
  on_pipeline_group_status_update = 'pipeline:group:status:update',
  monitor_pipeline_group_status = 'pipeline:group:status:monitor',
  on_error_count_update = 'pipeline:error:count:update',
  setup_orchestration_monitor = 'setup:orchestration:monitor',
  setup_orchestration_update = 'setup:orchestration:update',
}
