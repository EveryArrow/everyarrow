// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import MenuItem from './MenuItem';
import Analyze from './TemplatePages/everyarrow/Analyze';
import { ZONE_TYPES } from '../enums/ZoneTypes';

vi.mock('../projects/useActiveProjectId', () => ({ useActiveProjectId: () => 'remembered-project' }));
vi.mock('./TemplatePages/everyarrow/Analyze/AnalyzeDashboard', () => ({ default: () => <div>Dashboard</div> }));
vi.mock('./TemplatePages/everyarrow/Analyze/AnalyzeLogs', () => ({ default: () => <div>Logs</div> }));
vi.mock('./TemplatePages/everyarrow/Analyze/AnalyzeReports', () => ({ default: () => <div>Operations</div> }));

function Location() { const location = useLocation(); return <output>{location.pathname}{location.search}</output>; }

it.each([
  ['/analyze/reports?project_id=chosen-project', 'logs', '/analyze/logs?project_id=chosen-project'],
  ['/operations', 'connections', '/operations/connections?project_id=remembered-project'],
])('keeps project context when navigating from %s', async (initial, target, expected) => {
  const host = document.createElement('div'); const root = createRoot(host);
  try {
    await act(async () => root.render(<MemoryRouter initialEntries={[initial]}><Routes>
      <Route path="/:firstNav/:secondNav?" element={<><MenuItem zoneTypeId={ZONE_TYPES.ZONE_NAV_2} consoleZoneObject={{ name: 'Target', embedded_path: target }} /><Location /></>} />
    </Routes></MemoryRouter>));
    await act(async () => host.querySelector<HTMLElement>('.cursor-pointer')!.click());
    expect(host.querySelector('output')?.textContent).toBe(expected);
  } finally { await act(async () => root.unmount()); }
});

it('opens Operations by default and retains the project query', async () => {
  const host = document.createElement('div'); const root = createRoot(host);
  try {
    await act(async () => root.render(<MemoryRouter initialEntries={['/analyze?project_id=p']}><Analyze /><Location /></MemoryRouter>));
    expect(host.querySelector('output')?.textContent).toBe('/analyze/reports?project_id=p');
    expect(host.textContent).toContain('Operations');
  } finally { await act(async () => root.unmount()); }
});
