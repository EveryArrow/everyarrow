import { toast } from 'sonner';
import useSWR from 'swr';
import PipelinesLatestExecutionsGrid from './PipelinesLatestExecutionsGrid';
import Loader from '../../../../Loader';
import Statistics from './Statistics';
import { sendQuery } from '../../../../../hooks/useBackend';
import { usePerchStore } from '../../../../../store/perchStore';
import { unwrapResponse } from '../../../../../utils/unwrapResponse';
import {
  buildOperationsStatistics,
  buildOperationsQueryParams,
  buildOperationsSWRKey,
  OPERATIONS_WORKLOAD_CATEGORIES,
} from './operationsQuery';
import { useActiveProjectId } from '../../../../../projects/useActiveProjectId';

const toNumber = (value: unknown): number => {
  const numericValue = Number(value);
  return Number.isFinite(numericValue) ? numericValue : 0;
};

const requireData = (response: unknown): unknown => {
  const value = unwrapResponse(response);
  if (
    value &&
    typeof value === 'object' &&
    'error' in value &&
    typeof value.error === 'string'
  ) {
    throw new Error(value.error);
  }
  return value;
};

const loadOperationsHierarchy = (params: Record<string, unknown>) =>
  sendQuery(null, { type: 'get_operations_hierarchy', params });

const AnalyzeReports = () => {
  const { filterSettings } = usePerchStore();
  const projectId = useActiveProjectId();

  const queryParams = {
    ...buildOperationsQueryParams(filterSettings),
    ...(projectId ? { project_id: projectId } : {}),
  };
  const { data, isLoading } = useSWR(
    buildOperationsSWRKey(filterSettings),
    () =>
      Promise.all([
        sendQuery(null, {
          type: 'get_job_executions_count',
          params: {
            ...queryParams,
            workload_category: OPERATIONS_WORKLOAD_CATEGORIES.dataPipeline,
          },
        }).then((response) => toNumber(requireData(response))),
        sendQuery(null, {
          type: 'get_jobs_success_rate',
          params: {
            ...queryParams,
            workload_category: OPERATIONS_WORKLOAD_CATEGORIES.dataPipeline,
          },
        }).then((response) => toNumber(requireData(response))),
        sendQuery(null, {
          type: 'get_job_executions_count',
          params: {
            ...queryParams,
            workload_category: OPERATIONS_WORKLOAD_CATEGORIES.webService,
          },
        }).then((response) => toNumber(requireData(response))),
        sendQuery(null, {
          type: 'get_jobs_success_rate',
          params: {
            ...queryParams,
            workload_category: OPERATIONS_WORKLOAD_CATEGORIES.webService,
          },
        }).then((response) => toNumber(requireData(response))),
      ]),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );

  const [
    dataPipelineExecutions = 0,
    dataPipelineSuccessRate = 0,
    webServiceExecutions = 0,
    webServiceSuccessRate = 0,
  ] = data || [];
  const statistics = buildOperationsStatistics({
    dataPipelineExecutions,
    dataPipelineSuccessRate,
    webServiceExecutions,
    webServiceSuccessRate,
  });
  return (
    <div className="flex flex-col p-4">
      {isLoading && (
        <div className="z-50 absolute inset-0 flex items-center justify-center bg-black bg-opacity-50">
          <div className="bg-white rounded-lg shadow-lg p-6 flex items-center justify-center">
            <Loader />
          </div>
        </div>
      )}
      <div className="flex flex-col gap-4">
        <Statistics statistics={statistics} />
        <PipelinesLatestExecutionsGrid
          queryParams={queryParams}
          loadHierarchy={loadOperationsHierarchy}
        />
      </div>
    </div>
  );
};

export default AnalyzeReports;
