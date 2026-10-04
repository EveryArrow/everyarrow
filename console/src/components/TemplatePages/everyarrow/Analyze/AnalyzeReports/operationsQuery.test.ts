import { describe, expect, it } from 'vitest';
import {
  buildOperationsStatistics,
  buildOperationsQueryParams,
  buildOperationsSWRKey,
  OPERATIONS_METRIC_LABELS,
  OPERATIONS_WORKLOAD_CATEGORIES,
} from './operationsQuery';

describe('Operations query contract', () => {
  it('passes the internal-traffic choice with the shared Perch filters', () => {
    const params = buildOperationsQueryParams(
      {
        environment: 'All',
        application_name: 'All',
        system_name: 'EveryArrow',
        start_date: '2026-08-02T00:00:00.000Z',
        end_date: '2026-08-03T00:00:00.000Z',
        hide_internal_traffic: true,
      },
      new Date('2026-08-03T12:00:00.000Z')
    );

    expect(params).toEqual({
      environment: null,
      application_name: null,
      system_name: 'EveryArrow',
      start_time: '2026-08-02T00:00:00.000Z',
      end_time: '2026-08-03T00:00:00.000Z',
      hide_internal_traffic: true,
    });
  });

  it('uses current product terminology for every Operations metric', () => {
    expect(Object.values(OPERATIONS_METRIC_LABELS)).toEqual([
      'Data Pipelines Last 24 Hours Executions',
      'Data Pipelines Last 24 Hours Success Rate',
      'Web Services Last 24 Hours Executions',
      'Web Services Last 24 Hours Success Rate',
    ]);
  });

  it('maps Data Pipeline and Web Service values to the correct cards', () => {
    expect(
      buildOperationsStatistics({
        dataPipelineExecutions: 56,
        dataPipelineSuccessRate: 73.21,
        webServiceExecutions: 4,
        webServiceSuccessRate: 25,
      })
    ).toEqual([
      { key: 'Data Pipelines Last 24 Hours Executions', value: 56 },
      { key: 'Data Pipelines Last 24 Hours Success Rate', value: '73.21%' },
      { key: 'Web Services Last 24 Hours Executions', value: 4 },
      { key: 'Web Services Last 24 Hours Success Rate', value: '25.00%' },
    ]);
  });

  it('uses the authoritative backend workload categories', () => {
    expect(OPERATIONS_WORKLOAD_CATEGORIES).toEqual({
      dataPipeline: 'data_pipeline',
      webService: 'web_service',
    });
  });

  it('changes the shared request key when internal traffic visibility changes', () => {
    const filters = {
      environment: 'All',
      application_name: 'All',
      system_name: 'All',
      start_date: null,
      end_date: null,
      hide_internal_traffic: false,
    };

    expect(buildOperationsSWRKey(filters)).not.toEqual(
      buildOperationsSWRKey({
        ...filters,
        hide_internal_traffic: true,
      })
    );
  });
});
