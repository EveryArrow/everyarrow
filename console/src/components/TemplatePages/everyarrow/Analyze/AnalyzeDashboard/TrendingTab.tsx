import { toast } from 'sonner';
import useSWR from 'swr';
import { sendQuery } from '../../../../../hooks/useBackend';
import { usePerchStore } from '../../../../../store/perchStore';
import Loader from '../../../../Loader';
import { getPerchGlobalFiltersParams } from '../../../../../utils';
import { MetricLineChart, MetricRow } from './MetricCharts';

const TrendingTab = () => {
  const { filterSettings } = usePerchStore();
  const queryParams = getPerchGlobalFiltersParams(filterSettings);
  const { data, isLoading } = useSWR(
    ['get_trending_tab_data', queryParams],
    () => Promise.all([
      sendQuery(null, { type: 'get_job_executions_count_grouped_by_date', params: queryParams }),
      sendQuery(null, { type: 'get_job_executions_average_duration_grouped_by_date', params: queryParams }),
    ]),
    { revalidateOnFocus: false, revalidateOnReconnect: false, onError: (error) => toast.error(error.message) }
  );

  return (
    <div className="relative space-y-6 p-4">
      {isLoading && <div className="absolute inset-0 z-10 flex items-center justify-center bg-black/50"><div className="rounded-lg bg-white p-6 shadow"><Loader /></div></div>}
      <MetricLineChart title="Number of Executions" rows={(Array.isArray(data?.[0]) ? data[0] : []) as MetricRow[]} valueField="count" />
      <MetricLineChart title="Average Duration of Execution" rows={(Array.isArray(data?.[1]) ? data[1] : []) as MetricRow[]} valueField="duration" />
    </div>
  );
};

export default TrendingTab;
