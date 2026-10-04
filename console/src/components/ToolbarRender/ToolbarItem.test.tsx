import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import ToolbarItem from './ToolbarItem';
import type { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';

vi.mock('./PerchGlobalFilters', () => ({
  default: ({ toolbarItem }: { toolbarItem?: ConsoleZoneObjectModel }) => (
    <button type="button">{toolbarItem?.name}</button>
  ),
}));
vi.mock('../../utils', () => ({
  getIcon: () => () => <span>Icon</span>,
}));
vi.mock('./ApplicationSelectBox', () => ({ default: () => null }));
vi.mock('./GridButton', () => ({ default: () => null }));
vi.mock('./Logo', () => ({ default: () => null }));
vi.mock('./NotificationDropdown', () => ({ default: () => null }));
vi.mock('./PerchEnvironmentSelectBox', () => ({
  PerchEnvironmentSelectBox: () => null,
}));
vi.mock('./PipelineGroupSelectBox', () => ({ default: () => null }));
vi.mock('./PipelineSelectBox', () => ({ default: () => null }));
vi.mock('./Separator', () => ({ default: () => null }));
vi.mock('./Switch', () => ({ default: () => null }));
vi.mock('./UserDropdown', () => ({ default: () => null }));
vi.mock('./ProjectContextToolbar', () => ({ default: () => <span>Current project context</span> }));

const renderToolbarItem = (
  toolbarItem: ConsoleZoneObjectModel,
  route = '/analyze?view=dashboard'
) =>
  renderToStaticMarkup(
    <MemoryRouter initialEntries={[route]}>
      <ToolbarItem toolbarItem={toolbarItem} />
    </MemoryRouter>
  );

describe('metadata-authored Perch toolbar items', () => {
  it('renders project context only through its registered metadata component', () => {
    expect(renderToolbarItem({ component_key_name: 'project-context' })).toContain('Current project context');
  });
  it('resolves view navigation by registered component key', () => {
    const markup = renderToolbarItem({
      name: 'Dashboard',
      component_key_name: 'view-search-params-button',
      signal: 'dashboard',
      ui_icon: 'LuGauge',
    });

    expect(markup).toContain('Dashboard');
    expect(markup).toContain('bg-menu-item');
  });

  it('resolves filters by registered component key', () => {
    expect(
      renderToolbarItem({
        name: 'Filters',
        component_key_name: 'perch-global-filters',
      })
    ).toContain('Filters');
  });

  it('removes the generic filters control from Perch Operations only', () => {
    const toolbarItem = {
      name: 'Filters',
      component_key_name: 'perch-global-filters',
    };

    expect(renderToolbarItem(toolbarItem, '/analyze')).not.toContain('Filters');
    expect(
      renderToolbarItem(toolbarItem, '/analyze?view=calendar')
    ).not.toContain('Filters');
    expect(renderToolbarItem(toolbarItem, '/analyze?view=job-data')).toContain(
      'Filters'
    );
  });

  it('resolves the internal-traffic toggle by registered component key', () => {
    const markup = renderToolbarItem({
      name: 'Hide Internal Traffic',
      component_key_name: 'perch-internal-traffic-toggle',
    });

    expect(markup).toContain('Hide internal traffic');
    expect(markup).toContain('text-white');
  });
});
