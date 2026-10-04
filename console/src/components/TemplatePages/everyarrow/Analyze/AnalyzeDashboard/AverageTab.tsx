import { toast } from 'sonner';
import useSWR from 'swr';
import { sendQuery } from '../../../../../hooks/useBackend';
import { usePerchStore } from '../../../../../store/perchStore';
import Loader from '../../../../Loader';
import { getPerchGlobalFiltersParams } from '../../../../../utils';
import { MetricBarChart, MetricRow } from './MetricCharts';

const AverageTab = () => {
  const { filterSettings } = usePerchStore();
  const queryParams = getPerchGlobalFiltersParams(filterSettings);
  const { data, isLoading } = useSWR(
    ['get_average_tab_data', queryParams],
    () => Promise.all([
      sendQuery(null, { type: 'get_slowest_jobs_by_average_duration', params: queryParams }),
      sendQuery(null, { type: 'get_fastest_jobs_by_average_duration', params: queryParams }),
    ]),
    { revalidateOnFocus: false, revalidateOnReconnect: false, onError: (error) => toast.error(error.message) }
  );

  return (
    <div className="relative grid grid-cols-1 gap-6 p-4 md:grid-cols-2">
      {isLoading && <div className="absolute inset-0 z-10 flex items-center justify-center bg-black/50"><div className="rounded-lg bg-white p-6 shadow"><Loader /></div></div>}
      <MetricBarChart title="Slowest Jobs (Average)" rows={(data?.[0] ?? []) as MetricRow[]} valueField="duration" color="#FF9935" />
      <MetricBarChart title="Fastest Jobs (Average)" rows={(data?.[1] ?? []) as MetricRow[]} valueField="duration" color="#A7DDE8" />
    </div>
  );
};

export default AverageTab;
