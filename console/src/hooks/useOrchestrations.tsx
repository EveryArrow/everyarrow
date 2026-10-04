import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import useSWR from 'swr';
import { PipelineMetadataGroup } from '../models/everyarrow/PipelineMetadataGroup';
import { unwrapArrayResponse } from '../utils/resourcePayload';

const useOrchestrations = (
  incluePipelineMetadata: 'no' | 'names_only' | 'full' = 'names_only',
  projectId?: string
) => {
  const params = {
    include_pipeline_metadata: incluePipelineMetadata,
    ...(projectId ? { project_id: projectId } : {}),
  };
  return useSWR<PipelineMetadataGroup[]>(
    ['get_pipeline_metadata_groups', params],
    ([type, params]) =>
      sendQuery(null, { type, params }).then((res: unknown) =>
        unwrapArrayResponse<PipelineMetadataGroup>(res, [
          'pipeline_metadata_groups',
          'orchestrations',
          'groups',
        ])
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default useOrchestrations;
