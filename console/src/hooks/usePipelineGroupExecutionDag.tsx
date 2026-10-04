import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { DagNode } from '../types/pipeline';
import { unwrapResponse } from '../utils/unwrapResponse';

/**
 * SWR hook to fetch pipeline group execution DAG data.
 * It triggers when both customerId and groupId are provided.
 * Optionally, an executionId can be included.
 */
const usePipelineGroupExecutionDag = (
  groupId?: string,
  groupName?: string,
  executionId?: string,
  refreshInterval = 0
) => {
  return useSWR<DagNode[]>(
    groupId && groupName && executionId
      ? ['get_pipeline_execution_details', { groupId, groupName, executionId }]
      : null,
    async ([type, params]) => {
      const res = await sendQuery(null, { type, params });
      const data = unwrapResponse(res);
      if (Array.isArray(data)) return data as DagNode[];
      if (data && typeof data === 'object' && 'nodes' in data) {
        const nodes = (data as { nodes?: unknown }).nodes;
        if (Array.isArray(nodes)) return nodes as DagNode[];
      }

      // Compatibility read while older Event Manager deployments roll forward.
      const legacy = unwrapResponse(
        await sendQuery(null, {
          type: 'get_pipeline_group_execution_dag',
          params,
        })
      );
      return Array.isArray(legacy) ? (legacy as DagNode[]) : [];
    },
    {
      refreshInterval,
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error: Error) => {
        toast.error(error.message);
      },
    }
  );
};

export default usePipelineGroupExecutionDag;
