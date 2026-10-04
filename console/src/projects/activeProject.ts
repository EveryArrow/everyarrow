const ACTIVE_PROJECT_STORAGE_KEY = 'everyarrow.activeProjectId';
export const ACTIVE_PROJECT_CHANGED_EVENT = 'everyarrow:active-project-changed';

const PROJECT_QUERY_KEYS = ['project_id', 'projectId'] as const;
export const PROJECT_SELECTION_QUERY_KEY = 'select_project_for';

const browserSessionStorage = (): Storage | null =>
  typeof window === 'undefined' ? null : window.sessionStorage;

export const projectIdFromSearch = (search: string): string | null => {
  const params = new URLSearchParams(search);
  for (const key of PROJECT_QUERY_KEYS) {
    const value = params.get(key)?.trim();
    if (value) return value;
  }
  return null;
};

export const rememberActiveProject = (
  projectId: string,
  storage: Storage | null = browserSessionStorage()
) => {
  const normalizedProjectId = projectId.trim();
  if (!normalizedProjectId) return;
  if (storage?.getItem(ACTIVE_PROJECT_STORAGE_KEY) === normalizedProjectId) {
    return;
  }
  storage?.setItem(ACTIVE_PROJECT_STORAGE_KEY, normalizedProjectId);
  if (typeof window !== 'undefined' && storage === window.sessionStorage) {
    window.dispatchEvent(
      new CustomEvent(ACTIVE_PROJECT_CHANGED_EVENT, {
        detail: normalizedProjectId,
      })
    );
  }
};

export const activeProjectId = (
  search = typeof window === 'undefined' ? '' : window.location.search,
  storage: Storage | null = browserSessionStorage()
): string | null => {
  const queryProjectId = projectIdFromSearch(search);
  if (queryProjectId) {
    rememberActiveProject(queryProjectId, storage);
    return queryProjectId;
  }
  return storage?.getItem(ACTIVE_PROJECT_STORAGE_KEY)?.trim() || null;
};

export const isStandaloneProjectRoute = (pathname: string) =>
  /^\/(foundry|pipelines|orchestrations|connections|analyze)(?:\/|$)/i.test(
    pathname
  );

export const buildProjectConsoleRoute = (
  featurePath: string,
  projectId: string
) => {
  const path = featurePath.trim().toLowerCase();
  const normalizedPath =
    path === 'dittoe'
      ? 'pipelines'
      : path === 'event-manager'
        ? 'connections'
        : path === 'perch'
          ? 'analyze'
          : path;
  const params = new URLSearchParams({ project_id: projectId });
  if (normalizedPath === 'foundry') {
    params.set('view', 'detail');
    params.set('projectId', projectId);
  }
  return `/${normalizedPath}?${params.toString()}`;
};

export const buildProjectWorkspaceRoute = (projectId: string) =>
  `/projects/${encodeURIComponent(projectId.trim())}`;

export const buildProjectSelectionRoute = (featurePath: string) => {
  const params = new URLSearchParams({
    [PROJECT_SELECTION_QUERY_KEY]: featurePath.trim().toLowerCase(),
  });
  return `/projects?${params.toString()}`;
};

/** Identity changes must never retain a project selected under the previous principal. */
export const clearActiveProject = (
  storage: Storage | null = browserSessionStorage()
) => {
  storage?.removeItem(ACTIVE_PROJECT_STORAGE_KEY);
  // Identity boundary remounts subscribers after replacing the URL. Broadcasting here
  // would let old route listeners remember the previous query-string project again.
};
