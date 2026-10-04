import { FilterSettings } from '../../../../../models/Perch';

export const OPERATIONS_METRIC_LABELS = {
  dataPipelineExecutions: 'Data Pipelines Last 24 Hours Executions',
  dataPipelineSuccessRate: 'Data Pipelines Last 24 Hours Success Rate',
  webServiceExecutions: 'Web Services Last 24 Hours Executions',
  webServiceSuccessRate: 'Web Services Last 24 Hours Success Rate',
} as const;

export const OPERATIONS_WORKLOAD_CATEGORIES = {
  dataPipeline: 'data_pipeline',
  webService: 'web_service',
} as const;

interface OperationsMetricValues {
  dataPipelineExecutions: number;
  dataPipelineSuccessRate: number;
  webServiceExecutions: number;
  webServiceSuccessRate: number;
}

export const buildOperationsStatistics = ({
  dataPipelineExecutions,
  dataPipelineSuccessRate,
  webServiceExecutions,
  webServiceSuccessRate,
}: OperationsMetricValues) => [
  {
    key: OPERATIONS_METRIC_LABELS.dataPipelineExecutions,
    value: dataPipelineExecutions,
  },
  {
    key: OPERATIONS_METRIC_LABELS.dataPipelineSuccessRate,
    value: `${dataPipelineSuccessRate.toFixed(2)}%`,
  },
  {
    key: OPERATIONS_METRIC_LABELS.webServiceExecutions,
    value: webServiceExecutions,
  },
  {
    key: OPERATIONS_METRIC_LABELS.webServiceSuccessRate,
    value: `${webServiceSuccessRate.toFixed(2)}%`,
  },
];

export const buildOperationsQueryParams = (
  filterSettings: FilterSettings,
  currentTime = new Date()
) => {
  const previousDay = new Date(currentTime);
  previousDay.setDate(previousDay.getDate() - 1);

  return {
    environment:
      filterSettings.environment === 'All'
        ? null
        : filterSettings.environment,
    system_name:
      filterSettings.system_name === 'All'
        ? null
        : filterSettings.system_name,
    application_name:
      filterSettings.application_name === 'All'
        ? null
        : filterSettings.application_name,
    start_time: filterSettings.start_date || previousDay.toISOString(),
    end_time: filterSettings.end_date || currentTime.toISOString(),
    hide_internal_traffic: filterSettings.hide_internal_traffic ?? true,
  };
};

export const buildOperationsSWRKey = (filterSettings: FilterSettings) =>
  [
    'get_homepage_data',
    filterSettings.environment,
    filterSettings.application_name,
    filterSettings.system_name,
    filterSettings.start_date,
    filterSettings.end_date,
    filterSettings.hide_internal_traffic ?? true,
  ] as const;
