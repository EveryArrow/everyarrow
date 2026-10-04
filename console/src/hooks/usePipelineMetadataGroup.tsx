import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { PipelineMetadataGroup } from '../models/everyarrow/PipelineMetadataGroup';

function unwrap(res: unknown): unknown {
  const record = res && typeof res === 'object' ? res as Record<string, unknown> : {};
  const body = record.body && typeof record.body === 'object' ? record.body as Record<string, unknown> : {};
  const value = body.data ?? record.data ?? record.body ?? res;
  if (typeof value === 'string') {
    try {
      return JSON.parse(value);
    } catch {
      return value;
    }
  }
  return value;
}

const usePipelineMetadataGroup = (
  groupId?: string,
  incluePipelineMetadata: 'none' | 'names_only' | 'full' = 'full'
) => {
  return useSWR<PipelineMetadataGroup>(
    groupId
      ? [
          'get_pipeline_metadata_group',
          { id: groupId, include_pipeline_metadata: incluePipelineMetadata },
        ]
      : null,
    ([type, params]) => sendQuery(null, { type, params }).then((res: unknown) => unwrap(res) as PipelineMetadataGroup),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default usePipelineMetadataGroup;
