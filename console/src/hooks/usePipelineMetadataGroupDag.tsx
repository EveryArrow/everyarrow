import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { DagNode } from '../types/pipeline';
import { unwrapResponse } from '../utils/unwrapResponse';

/**
 * SWR hook to fetch pipeline metadata group DAG data.
 * It triggers when both customerId and groupId are provided.
 */
const usePipelineMetadataGroupDag = (groupId?: string) => {
  return useSWR<DagNode[]>(
    groupId
      ? ['get_pipeline_metadata_group_dag', { pipeline_group_id: groupId }]
      : null,
    async ([type, params]) => {
      const res = await sendQuery(null, { type, params });
      const data = unwrapResponse(res);
      return Array.isArray(data) ? (data as DagNode[]) : [];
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

export default usePipelineMetadataGroupDag;
