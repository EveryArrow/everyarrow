export class PipelineMetadataDependency {
  /**
   * The ID of the orchestration group.
   */
  groupId: string;

  /**
   * The ID of the pipeline metadata.
   */
  pipelineMetadataId: string;

  /**
   * The ID of the dependent pipeline metadata.
   */
  dependentPipelineMetadataId: string;

  /**
   * Indicates whether the pipeline should run even if errors occur in the dependent pipeline.
   */
  runOnErrors: boolean;

  /**
   * Parameterized constructor.
   *
   * @param groupId The ID of the orchestration group.
   * @param pipelineMetadataId The ID of the pipeline metadata.
   * @param dependentPipelineMetadataId The ID of the dependent pipeline metadata.
   * @param runOnErrors True if the pipeline should run even if errors occur in the dependent pipeline, false otherwise.
   */
  constructor(
    groupId: string = '',
    pipelineMetadataId: string = '',
    dependentPipelineMetadataId: string = '',
    runOnErrors: boolean = false
  ) {
    this.groupId = groupId;
    this.pipelineMetadataId = pipelineMetadataId;
    this.dependentPipelineMetadataId = dependentPipelineMetadataId;
    this.runOnErrors = runOnErrors;
  }
}
