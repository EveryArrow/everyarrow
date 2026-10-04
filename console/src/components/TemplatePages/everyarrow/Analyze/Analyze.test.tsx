import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import Analyze from '.';

vi.mock('./AnalyzeDashboard', () => ({ default: () => <div>Dashboard</div> }));
vi.mock('./AnalyzeLogs', () => ({ default: () => <div>Logs</div> }));
vi.mock('./AnalyzeReports', () => ({
  default: () => <div>Operations report</div>,
}));
const renderAnalyze = (view: string) =>
  renderToStaticMarkup(
    <MemoryRouter initialEntries={[`/?view=${view}`]}>
      <Analyze />
    </MemoryRouter>
  );

describe('Analyze content routing', () => {
  it('renders Operations without a duplicate page-local toolbar', () => {
    const markup = renderAnalyze('calendar');

    expect(markup).toContain('Operations report');
    expect(markup).not.toContain('<nav');
    expect(markup).not.toContain('Hide internal traffic');
    expect(markup).not.toContain('Filters');
  });

  it('continues to route Dashboard and Logs content by view', () => {
    expect(renderAnalyze('dashboard')).toContain('Dashboard');
    expect(renderAnalyze('job-data')).toContain('Logs');
  });
});
