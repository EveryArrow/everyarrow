import { useEffect } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import AnalyzeDashboard from './AnalyzeDashboard';
import AnalyzeLogs from './AnalyzeLogs';
import AnalyzeReports from './AnalyzeReports';
import { resolveAnalyzeView, type AnalyzeView } from './analyzeRoutes';

const views: Record<AnalyzeView, React.ComponentType> = {
  dashboard: AnalyzeDashboard,
  'job-data': AnalyzeLogs,
  calendar: AnalyzeReports,
};

export default function Analyze() {
  const location = useLocation();
  const navigate = useNavigate();
  useEffect(() => {
    if (/^\/(analyze|perch)\/?$/.test(location.pathname) && !new URLSearchParams(location.search).has('view')) {
      navigate(`/analyze/reports${location.search}`, { replace: true });
    }
  }, [location.pathname, location.search, navigate]);
  const currentView = resolveAnalyzeView(location.pathname, location.search);

  const Component = views[currentView];

  return (
    <div className="flex h-full min-h-0 flex-col bg-slate-50">
      <div className="min-h-0 flex-1 overflow-auto">
        <Component />
      </div>
    </div>
  );
}
