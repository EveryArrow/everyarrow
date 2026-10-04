import { useLayoutEffect, useState } from 'react';
import { useConsoleStore } from '../store/consoleStore';
import ZoneGenerator from '../components/ZoneGenerator';
import Loader from '../components/Loader';
import { useNavigate } from 'react-router-dom';
import useLastVisitedUrl from '../hooks/useLastVisitedUrl';
import { useAuthProvider } from '../hooks/useAuthProvider';
import { findConsoleZoneObjectByPath } from '../utils';
import { selectAuthenticatedRootRoute } from '../projects/authenticatedRootRoute';

function ConsoleHomepage() {
  const consoleMetadata = useConsoleStore((state) => state.consoleMetadata);
  const consoleInfo = useConsoleStore((state) => state.consoleInfo);
  const navigate = useNavigate();
  const { getLastVisitedUrl } = useLastVisitedUrl();
  const { isAuthenticated } = useAuthProvider();
  const [isResolvingInitialRoute, setIsResolvingInitialRoute] = useState(
    () => window.location.pathname === '/'
  );

  const effectiveZones = consoleMetadata?.zones ?? [];

  useLayoutEffect(() => {
    const handleRedirection = async () => {
      if (window.location.pathname !== '/') {
        setIsResolvingInitialRoute(false);
        return;
      }

      const redirectTo = localStorage.getItem('redirect_to');
      const explicitDestination = selectAuthenticatedRootRoute({
        isAuthenticated,
        redirectTo,
        projectsAvailable: true,
      });
      if (redirectTo) {
        localStorage.removeItem('redirect_to');
        if (explicitDestination) {
          navigate(explicitDestination, { replace: true });
          return;
        }
      }

      try {
        if (!isAuthenticated) {
          return;
        }

        const lastVisitedUrl = await getLastVisitedUrl();
        if (window.location.pathname !== '/') {
          return;
        }

        const route = selectAuthenticatedRootRoute({
          isAuthenticated,
          projectsAvailable: true,
          fallbackCandidates: [
            lastVisitedUrl,
            consoleInfo?.default_route_path,
            '/pipelines',
            '/connections',
          ],
          isKnownRoute: (candidate) =>
            Boolean(
              consoleMetadata &&
              findConsoleZoneObjectByPath(
                consoleMetadata,
                candidate.split(/[?#]/, 1)[0]
              )
            ),
        });
        if (!route) return;
        navigate(route, { replace: true });
      } catch (error) {
        console.error('Failed to redirect to last visited URL:', error);
        navigate('/projects', { replace: true });
      }
    };

    handleRedirection();
  }, [
    consoleInfo?.default_route_path,
    consoleMetadata,
    navigate,
    getLastVisitedUrl,
    isAuthenticated,
  ]);

  if (
    isResolvingInitialRoute ||
    !consoleMetadata ||
    Object.keys(consoleMetadata).length === 0
  ) {
    return <Loader />;
  }

  return <ZoneGenerator zoneMetadata={effectiveZones} />;
}

export default ConsoleHomepage;
