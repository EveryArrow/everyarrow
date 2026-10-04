import type { PipelineMetadata } from '../../../../../models/everyarrow/PipelineMetadata';

export interface OrchestrationEndpointIdentity {
  id: number | null;
  name: string | null;
}

const describeEndpoint = (endpoint: OrchestrationEndpointIdentity) =>
  `${endpoint.name?.trim() || 'Unnamed connection'} (#${endpoint.id ?? 'missing'})`;

export const validateOrchestrationEndpointSelection = (
  source: OrchestrationEndpointIdentity,
  target: OrchestrationEndpointIdentity
) => {
  if (!Number.isInteger(source.id) || !source.name?.trim()) {
    throw new Error(
      'Select a valid source connection before creating the orchestration.'
    );
  }
  if (!Number.isInteger(target.id) || !target.name?.trim()) {
    throw new Error(
      'Select a valid target connection before creating the orchestration.'
    );
  }
  if (source.id === target.id) {
    throw new Error(
      `Source and target must be different connections. Both currently use ${describeEndpoint(source)}.`
    );
  }
};

export const validateGeneratedPipelineEndpoints = (
  pipelineMetadataList: PipelineMetadata[],
  source: OrchestrationEndpointIdentity,
  target: OrchestrationEndpointIdentity
) => {
  validateOrchestrationEndpointSelection(source, target);

  pipelineMetadataList.forEach((pipeline, index) => {
    const generatedSource = pipeline.sourceResourceToProcess?.server;
    const generatedTarget = pipeline.targetResourceToProcess?.server;
    const pipelineLabel = pipeline.shortName?.trim() || `Pipeline ${index + 1}`;

    if (
      generatedSource?.id !== source.id ||
      generatedSource?.name?.trim() !== source.name?.trim()
    ) {
      throw new Error(
        `${pipelineLabel} does not use the selected source ${describeEndpoint(source)}. Go back and reselect the source resources.`
      );
    }
    if (
      generatedTarget?.id !== target.id ||
      generatedTarget?.name?.trim() !== target.name?.trim()
    ) {
      throw new Error(
        `${pipelineLabel} does not use the selected target ${describeEndpoint(target)}. Go back and reselect the target resources.`
      );
    }
  });
};
