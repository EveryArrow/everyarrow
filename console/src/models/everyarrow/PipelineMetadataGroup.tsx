import { PipelineMetadata } from './PipelineMetadata';
import { PipelineMetadataDependency } from './PipelineMetadataDependency';

export interface PipelineMetadataGroup {
  /**
   * The list of pipeline metadata belonging to this group.
   */
  pipelineMetadataList?: PipelineMetadata[];

  /**
   * The ID of the pipeline metadata group.
   */
  id: string;

  /**
   * The name of the pipeline metadata group.
   */
  name?: string;

  /**
   * The description of the pipeline metadata group.
   */
  description?: string;

  /**
   * The list of dependencies associated with this group.
   * Note: This list has not been included in the PipelineMetadata class because dependencies exist on a group level
   * rather than at the PipelineMetadata level.
   */
  dependencies?: PipelineMetadataDependency[];

  is_created_by_system: boolean;
}
