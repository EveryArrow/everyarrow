import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { PipelineMetadata } from '../models/everyarrow/PipelineMetadata';
import { unwrapResponse } from '../utils/unwrapResponse';

interface PipelineMetadataResponse {
  id: string;
  pipeline_metadata: PipelineMetadata;
}

function normalizePipelineMetadataResponse(
  value: unknown
): PipelineMetadataResponse | null {
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    return null;
  }

  const response = value as Record<string, unknown>;
  const pipelineMetadata = response.pipeline_metadata;
  if (
    response.success === false ||
    !pipelineMetadata ||
    typeof pipelineMetadata !== 'object' ||
    Array.isArray(pipelineMetadata)
  ) {
    if (typeof response.message === 'string') {
      toast.error(response.message);
    }
    return null;
  }

  const pipelineMetadataRecord = pipelineMetadata as Record<string, unknown>;
  const id = response.id ?? pipelineMetadataRecord.id;
  if (typeof id !== 'string') {
    return null;
  }

  return {
    id,
    pipeline_metadata: {
      ...pipelineMetadataRecord,
      id,
    } as unknown as PipelineMetadata,
  };
}

const usePipelineMetadata = (
  pipelineMetadataId: string | null,
  projectId?: string
) => {
  return useSWR<PipelineMetadataResponse | null>(
    pipelineMetadataId
      ? [
          'get_pipeline_metadata',
          {
            id: pipelineMetadataId,
            ...(projectId ? { project_id: projectId } : {}),
          },
        ]
      : null,
    async ([type, params]) => {
      const response = unwrapResponse(await sendQuery(null, { type, params }));

      return normalizePipelineMetadataResponse(response);
    },
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default usePipelineMetadata;
