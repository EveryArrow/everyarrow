import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { PipelineMetadataName } from '../models/everyarrow/PipelineMetadataName';
import useSWR from 'swr';
import { unwrapArrayResponse } from '../utils/resourcePayload';

const usePipelineMetadataNames = () => {
  return useSWR<PipelineMetadataName[]>(
    ['get_pipeline_metadata_names', {}],
    ([type, params]) =>
      sendQuery(null, { type, params }).then((res: unknown) =>
        unwrapArrayResponse<PipelineMetadataName>(res, [
          'pipeline_metadata_names',
          'pipeline_names',
          'names',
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

export default usePipelineMetadataNames;
