import { describe, expect, it } from 'vitest';

import { normalizeAnalyzeView, resolveAnalyzeView } from './analyzeRoutes';

describe('normalizeAnalyzeView', () => {
  it('resolves second-level routes and preserves legacy view links', () => {
    expect(resolveAnalyzeView('/analyze', '?project_id=p')).toBe('calendar');
    expect(resolveAnalyzeView('/analyze/reports', '?project_id=p')).toBe('calendar');
    expect(resolveAnalyzeView('/analyze/dashboard', '?view=calendar')).toBe('dashboard');
    expect(resolveAnalyzeView('/analyze/logs', '?project_id=p')).toBe('job-data');
    expect(resolveAnalyzeView('/analyze', '?view=job-data')).toBe('job-data');
    expect(resolveAnalyzeView('/perch/logs', '')).toBe('job-data');
  });
  it('preserves supported views and defaults legacy values to operations', () => {
    expect(normalizeAnalyzeView('dashboard')).toBe('dashboard');
    expect(normalizeAnalyzeView('job-data')).toBe('job-data');
    expect(normalizeAnalyzeView('calendar')).toBe('calendar');
    expect(normalizeAnalyzeView('reports')).toBe('calendar');
    expect(normalizeAnalyzeView(null)).toBe('calendar');
  });
});
