import { TemplateType } from './TemplateType';
import { PipelineMetadataBase } from './PipelineMetadataBase';
import { Resource } from './Resource';
import { SourceToTargetMapping } from './SourceToTargetMapping';

export interface PipelineMetadata extends PipelineMetadataBase {
  /**
   * This represents the source of the data for pipeline
   */
  sourceResourceToProcess: Resource;

  /**
   * This represents the target of the data for pipeline
   */
  targetResourceToProcess: Resource;

  /**
   * The templateType is an enum whose values represent an abstract concept that relate source to target.
   */
  templateType: TemplateType;

  /**
   * The SourceToTarget Map holds the intersectional mapping between source and target
   * on an individual field level.
   */
  S2TMap: SourceToTargetMapping[];
}
