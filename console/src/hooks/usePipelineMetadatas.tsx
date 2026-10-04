import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { PipelineMetadata } from '../models/everyarrow/PipelineMetadata';
import { unwrapArrayResponse } from '../utils/resourcePayload';

export interface UsePipelineMetadatasResponse {
  created_at: Date;
  id: string;
  name: string;
  updated_at: Date;
  pipeline_metadata: PipelineMetadata;
}

const usePipelineMetadatas = (infoLevel: 'basic' | 'default' = 'default') => {
  return useSWR<UsePipelineMetadatasResponse[]>(
    ['get_pipeline_metadatas', infoLevel],
    ([type, infoLevel]) =>
      sendQuery(null, {
        type,
        params: {
          info_level: infoLevel,
        },
      }).then((res: unknown) =>
        unwrapArrayResponse<UsePipelineMetadatasResponse>(res, [
          'pipeline_metadatas',
          'pipeline_metadata',
          'pipelines',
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

export default usePipelineMetadatas;
