import useSWR from 'swr';
import { toast } from 'sonner';
import { sendQuery } from './useBackend';
import { InstrumentExecution } from '../models/everyarrow/InstrumentExecution';
import { unwrapResponse } from '../utils/unwrapResponse';

const usePipelineGroupInstrumentUnitExecutions = (
  groupName?: string,
  groupId?: string,
  refreshInterval = 0
) => {
  return useSWR<InstrumentExecution[]>(
    groupName
      ? ['get_pipeline_group_instrument_unit_executions', { name: groupName, pipeline_group_id: groupId }]
      : null,
    ([type, params]) =>
      sendQuery(null, { type, params }).then((res: unknown) => {
        const data = unwrapResponse(res);
        return Array.isArray(data) ? (data as InstrumentExecution[]) : [];
      }),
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

export default usePipelineGroupInstrumentUnitExecutions;
