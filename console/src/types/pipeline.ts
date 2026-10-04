// Node data for DAG visualization
export interface DagNodeData {
  id: string;
  label: string;
  status?: PipelineStatus;
  duration?: number;
  start_time?: string;
  end_time?: string;
  metadata_id?: string;
  execution_id?: string;
  group_execution_id?: string;
  error_message?: string;
  failure_code?: string;
  failure_message?: string;
  status_version?: number;
  provider?: string;
  instance_id?: string;
  last_heartbeat_at?: string;
  queued_at?: string;
  provisioning_at?: string;
  started_at?: string;
  finished_at?: string;
  summary_available?: boolean;
  summary_updated_at?: string;
  updated_at?: string;
}

// Node for DAG visualization with dependencies
export interface DagNode {
  id: string;
  data: {
    label: string;
    status?: PipelineStatus;
    duration?: number;
    metadata_id?: string;
    execution_id?: string;
    group_execution_id?: string;
    failure_code?: string;
    failure_message?: string;
    status_version?: number;
    provider?: string;
    instance_id?: string;
    last_heartbeat_at?: string;
    queued_at?: string;
    provisioning_at?: string;
    started_at?: string;
    finished_at?: string;
    summary_available?: boolean;
    summary_updated_at?: string;
    updated_at?: string;
    isPreview?: boolean;
    [key: string]: unknown;
  };
  dependencies?: string[];
  position?: { x: number; y: number };
}

export type PipelineStatus =
  | 'PENDING'
  | 'PROVISIONING'
  | 'SUCCESSFUL'
  | 'COMPLETED_WITH_ERRORS'
  | 'IN_PROGRESS'
  | 'RUNNING'
  | 'HEARTBEAT'
  | 'QUEUED'
  | 'FAILED'
  | 'WAITING'
  | 'TIMED_OUT'
  | 'CANCELLED';
