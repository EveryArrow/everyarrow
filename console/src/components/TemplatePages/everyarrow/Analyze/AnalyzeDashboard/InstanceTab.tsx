import { toast } from 'sonner';
import useSWR from 'swr';
import { sendQuery } from '../../../../../hooks/useBackend';
import { usePerchStore } from '../../../../../store/perchStore';
import Loader from '../../../../Loader';
import { getPerchGlobalFiltersParams } from '../../../../../utils';
import { ProgressRing } from '../../../../progress-ring';
import { MetricBarChart, MetricRow } from './MetricCharts';

const InstanceTab = () => {
  const { filterSettings } = usePerchStore();
  const queryParams = getPerchGlobalFiltersParams(filterSettings);
  const { data, isLoading } = useSWR(
    ['get_instance_tab_data', queryParams],
    () => Promise.all([
      sendQuery(null, { type: 'get_slowest_jobs', params: queryParams }),
      sendQuery(null, { type: 'get_fastest_jobs', params: queryParams }),
      sendQuery(null, { type: 'get_least_executed_jobs', params: queryParams }),
      sendQuery(null, { type: 'get_most_executed_jobs', params: queryParams }),
      sendQuery(null, { type: 'get_jobs_with_most_errors', params: queryParams }),
      sendQuery(null, { type: 'get_jobs_success_rate', params: queryParams }),
    ]),
    { revalidateOnFocus: false, revalidateOnReconnect: false, onError: (error) => toast.error(error.message) }
  );

  const rows = (index: number) => (Array.isArray(data?.[index]) ? data[index] : []) as MetricRow[];
  const successRate = typeof data?.[5] === 'number' ? data[5] : Number(data?.[5] ?? 0);

  return (
    <div className="relative grid grid-cols-1 gap-6 p-4 md:grid-cols-3">
      {isLoading && <div className="absolute inset-0 z-10 flex items-center justify-center bg-black/50"><div className="rounded-lg bg-white p-6 shadow"><Loader /></div></div>}
      <MetricBarChart title="Slowest Jobs" rows={rows(0)} valueField="duration" color="#FF9935" />
      <MetricBarChart title="Fastest Jobs" rows={rows(1)} valueField="duration" color="#A7DDE8" />
      <MetricBarChart title="Least Executed Jobs" rows={[...rows(2)].sort((a, b) => Number(a.count ?? 0) - Number(b.count ?? 0))} valueField="count" color="#E68930" />
      <MetricBarChart title="Most Executed Jobs" rows={rows(3)} valueField="count" color="#8EC9DB" />
      <MetricBarChart title="Jobs With Most Errors" rows={rows(4)} valueField="count" color="#FFA048" />
      <section className="grid place-items-center rounded-lg bg-white p-4 shadow"><ProgressRing value={successRate} title="Jobs Success Rate" size={280} /></section>
    </div>
  );
};

export default InstanceTab;
