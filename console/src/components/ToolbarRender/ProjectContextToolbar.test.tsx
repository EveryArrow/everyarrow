// @vitest-environment jsdom
import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import type { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { ZONE_TYPES } from '../../enums/ZoneTypes';
import { rememberActiveProject } from '../../projects/activeProject';
import ProjectContextToolbar from './ProjectContextToolbar';
import ProjectContextLabel from '../ProjectContextLabel';

const fixtures = vi.hoisted(() => ({
  current: { component_key_name: 'pipelines' } as ConsoleZoneObjectModel,
  projects: {
    component_key_name: 'projects',
    route_path: '/projects',
  } as ConsoleZoneObjectModel,
  lookup: vi.fn((id?: string) => ({
    data: id ? { id, name: `Name ${id}` } : undefined,
    error: undefined as Error | undefined,
  })),
}));
vi.mock('../../hooks/useCurrentConsoleZoneObjectByPath', () => ({
  useCurrentConsoleZoneObjectByPath: () => fixtures.current,
}));
vi.mock('../../projects/useProjects', () => ({
  useProject: (id?: string) => fixtures.lookup(id),
}));
vi.mock('../../store/consoleStore', () => ({
  useConsoleStore: (select: (state: unknown) => unknown) =>
    select({
      consoleMetadata: {
        zones: [
          {
            zone_type_id: ZONE_TYPES.ZONE_NAV_1,
            console_zone_objects: [fixtures.projects],
          },
        ],
      },
    }),
}));

beforeEach(() => {
  sessionStorage.clear();
  fixtures.current = { component_key_name: 'pipelines' };
  fixtures.projects = {
    component_key_name: 'projects',
    route_path: '/projects',
  };
  fixtures.lookup.mockReset().mockImplementation((id?: string) => ({
    data: id ? { id, name: `Name ${id}` } : undefined,
    error: undefined,
  }));
});
const render = (path: string) =>
  renderToStaticMarkup(
    <MemoryRouter initialEntries={[path]}>
      <ProjectContextToolbar />
    </MemoryRouter>
  );

it.each(['pipelines', 'foundry', 'connections', 'analyze'])(
  'shows the exact URL project on %s without a Change link',
  (feature) => {
    rememberActiveProject('remembered');
    fixtures.current = { component_key_name: feature };
    const markup = render(
      `/${feature}?project_id=chosen&projectId=wrong&surface_id=old`
    );
    expect(markup).toContain('Name chosen');
    expect(markup).not.toContain('Name remembered');
    expect(markup).not.toContain('href=');
    expect(markup).not.toContain('Change');
    expect(markup).not.toContain('surface_id');
  }
);

it('shows global scope on Admin despite a remembered project and does not fetch a project name', () => {
  fixtures.current = {
    component_key_name: 'admin-configuration',
    embedded_path: 'deployment-settings',
  };
  rememberActiveProject('chosen');
  expect(render('/admin/deployment-settings')).toContain(
    'Platform — All projects'
  );
  expect(fixtures.lookup).not.toHaveBeenCalled();
});

it('shows missing context and respects unavailable or denied project navigation', () => {
  expect(render('/pipelines')).toContain('Select a project');
  fixtures.projects.authorization_audit = {
    allowed: false,
    enforced: true,
    mode: 'enforced',
    required_count: 1,
  };
  expect(render('/pipelines')).not.toContain('href=');
  fixtures.projects = {
    component_key_name: 'projects',
    route_path: 'https://outside.example',
  };
  expect(render('/pipelines')).not.toContain('href=');
});

it('never labels a request with stale or unauthorized project data, including wizard labels', () => {
  fixtures.lookup.mockReturnValue({
    data: { id: 'old', name: 'Old project' },
    error: undefined,
  });
  let markup = renderToStaticMarkup(<ProjectContextLabel projectId="new" />);
  expect(markup).toContain('Loading project');
  expect(markup).not.toContain('Old project');
  fixtures.lookup.mockReturnValue({
    data: undefined,
    error: new Error('Denied'),
  });
  markup = renderToStaticMarkup(<ProjectContextLabel projectId="new" />);
  expect(markup).toContain('Project unavailable');
});
it('does not label mixed Security scope as all projects', () => {
  fixtures.current = { component_key_name: 'security' };
  expect(render('/security/user-roles?project_id=chosen')).toContain(
    'Security — scope shown in each view'
  );
  expect(render('/security/user-roles?project_id=chosen')).not.toContain(
    'All projects'
  );
});
