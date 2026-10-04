import type { PipelineMetadata } from '../models/everyarrow/PipelineMetadata';

export interface ProjectPipelineSummary {
  id: string;
  name?: string;
  project_id?: string;
}

export interface ProjectOrchestration {
  id: string;
  project_id: string;
  name?: string;
  description?: string | null;
  created_at: string;
  updated_at: string;
  is_created_by_system: boolean;
  pipelineMetadataList?: ProjectPipelineSummary[];
}

export interface ProjectPipelineRecord {
  id: string;
  project_id: string;
  name: string;
  created_at: string;
  updated_at: string;
  pipeline_metadata: PipelineMetadata;
}

export type DittoeRunnerProvider = 'DOCKER' | 'EC2';

export interface DittoeRunnerProviderOption {
  provider: DittoeRunnerProvider;
  available: boolean;
  default: boolean;
}

export interface UpdateProjectOrchestrationInput {
  name?: string;
  description?: string;
}

export interface UpdateProjectPipelineInput {
  pipelineMetadata: PipelineMetadata;
  sourceServerId: number;
  targetServerId: number;
}
