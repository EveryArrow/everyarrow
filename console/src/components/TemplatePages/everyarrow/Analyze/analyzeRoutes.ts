export type AnalyzeView = 'dashboard' | 'calendar' | 'job-data';

export const normalizeAnalyzeView = (value: string | null): AnalyzeView =>
  value === 'logs' ? 'job-data' : value === 'dashboard' || value === 'job-data' ? value : 'calendar';

export const resolveAnalyzeView = (pathname: string, search: string): AnalyzeView => {
  const parts = pathname.split('/').filter(Boolean);
  return normalizeAnalyzeView(parts.length > 1 ? parts[1] : new URLSearchParams(search).get('view'));
};
