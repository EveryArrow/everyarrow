import { describe, expect, it } from 'vitest';
import { metricTooltipEntry } from './MetricCharts';

describe('MetricCharts tooltip selection', () => {
  const payload = [
    { dataKey: 'send_task', name: 'send_task', value: 12 },
    { dataKey: 'start_task', name: 'start_task', value: 34 },
  ];

  it('returns only the hovered line name and value', () => {
    expect(metricTooltipEntry(payload, 'start_task')).toEqual({
      name: 'start_task',
      value: 34,
    });
  });

  it('does not fall back to displaying every series', () => {
    expect(metricTooltipEntry(payload, null)).toBeNull();
    expect(metricTooltipEntry(payload, 'missing_series')).toBeNull();
  });
});
