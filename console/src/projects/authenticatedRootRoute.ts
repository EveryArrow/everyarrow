import { normalizeConsoleRoutePath } from '../modules/consoleModules';

const safeInternalRoute = (value?: string | null): string | null => {
  const candidate = value?.trim();
  if (!candidate || !candidate.startsWith('/') || candidate.startsWith('//')) {
    return null;
  }
  return normalizeConsoleRoutePath(candidate) ?? null;
};

interface AuthenticatedRootRouteOptions {
  isAuthenticated: boolean;
  redirectTo?: string | null;
  projectsAvailable: boolean;
  fallbackCandidates?: Array<string | null | undefined>;
  isKnownRoute?: (route: string) => boolean;
}

export const selectAuthenticatedRootRoute = ({
  isAuthenticated,
  redirectTo,
  projectsAvailable,
  fallbackCandidates = [],
  isKnownRoute = () => true,
}: AuthenticatedRootRouteOptions): string | null => {
  const explicitRoute = safeInternalRoute(redirectTo);
  if (explicitRoute && explicitRoute !== '/') {
    return explicitRoute;
  }
  if (!isAuthenticated) {
    return null;
  }
  if (projectsAvailable) {
    return '/projects';
  }
  for (const candidate of fallbackCandidates) {
    const route = safeInternalRoute(candidate);
    if (route && route !== '/' && isKnownRoute(route)) {
      return route;
    }
  }
  return '/pipelines';
};
