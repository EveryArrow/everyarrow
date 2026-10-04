import { describe, expect, it } from 'vitest';
import {
  activeProjectId,
  buildProjectConsoleRoute,
  buildProjectSelectionRoute,
  buildProjectWorkspaceRoute,
  isStandaloneProjectRoute,
  projectIdFromSearch,
  rememberActiveProject,
} from './activeProject';

const memoryStorage = () => {
  const values = new Map<string, string>();
  return {
    get length() { return values.size; },
    clear: () => values.clear(),
    key: (index: number) => [...values.keys()][index] ?? null,
    removeItem: (key: string) => { values.delete(key); },
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => values.set(key, value),
  } satisfies Storage;
};

describe('active project navigation', () => {
  it('resolves and remembers project context', () => {
    const storage = memoryStorage();
    expect(projectIdFromSearch('?projectId=project-1')).toBe('project-1');
    expect(activeProjectId('?project_id=project-2', storage)).toBe('project-2');
    expect(activeProjectId('', storage)).toBe('project-2');
    rememberActiveProject('project-3', storage);
    expect(activeProjectId('', storage)).toBe('project-3');
  });

  it('does not rewrite an unchanged project while resolving a project route', () => {
    let writes = 0;
    const values = new Map<string, string>();
    const storage = {
      getItem: (key: string) => values.get(key) ?? null,
      setItem: (key: string, value: string) => {
        writes += 1;
        values.set(key, value);
      },
    } as unknown as Storage;

    rememberActiveProject('project-1', storage);
    expect(activeProjectId('?project_id=project-1', storage)).toBe('project-1');
    expect(writes).toBe(1);
  });

  it('builds standalone routes with the selected project', () => {
    expect(buildProjectConsoleRoute('foundry', 'project-1')).toBe(
      '/foundry?project_id=project-1&view=detail&projectId=project-1'
    );
    expect(buildProjectConsoleRoute('dittoe', 'project-1')).toBe(
      '/pipelines?project_id=project-1'
    );
    expect(buildProjectConsoleRoute('event-manager', 'project-1')).toBe(
      '/connections?project_id=project-1'
    );
    expect(isStandaloneProjectRoute('/connections')).toBe(true);
    expect(isStandaloneProjectRoute('/security')).toBe(false);
  });

  it('builds the persistent workspace route used by project Open actions', () => {
    expect(buildProjectWorkspaceRoute('project-1')).toBe('/projects/project-1');
  });

  it('builds an explicit project-selection route for scoped features', () => {
    expect(buildProjectSelectionRoute('Foundry')).toBe(
      '/projects?select_project_for=foundry'
    );
    expect(buildProjectSelectionRoute('event-manager')).toBe(
      '/projects?select_project_for=event-manager'
    );
  });
});
