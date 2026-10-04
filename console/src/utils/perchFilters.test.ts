import { describe, expect, it } from 'vitest';
import { getPerchGlobalFiltersParams } from './index';

describe('getPerchGlobalFiltersParams', () => {
  it('passes the shared internal-traffic choice to every Perch dashboard query', () => {
    expect(
      getPerchGlobalFiltersParams({
        environment: null,
        application_name: 'Event Manager',
        system_name: 'EveryArrow',
        start_date: '2026-08-18T00:00:00.000Z',
        end_date: '2026-08-18T23:59:59.999Z',
        hide_internal_traffic: true,
      })
    ).toEqual({
      environment: null,
      application_name: 'Event Manager',
      system_name: 'EveryArrow',
      start_time: '2026-08-18T00:00:00.000Z',
      end_time: '2026-08-18T23:59:59.999Z',
      hide_internal_traffic: true,
    });
  });
});
