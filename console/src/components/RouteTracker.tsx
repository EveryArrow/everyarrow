import { useEffect, useRef } from 'react';
import { useLocation } from 'react-router-dom';
import { sendEvent } from '../hooks/useBackend';
import { useAuthProvider } from '../hooks/useAuthProvider';
import { claimRouteForTracking } from './routeTracking';
import { mayPersistPrincipalData } from '../services/impersonationTransport';

const UNTRACKED_PATHS = ['/', '/ec2-status', '/404', '/500'];

interface RouteTrackerProps {
  children: React.ReactNode;
}

export default function RouteTracker({ children }: RouteTrackerProps) {
  const location = useLocation();
  const { isAuthenticated } = useAuthProvider();
  const lastTrackedUrlRef = useRef<string | null>(null);
  const { pathname, search, hash } = location;

  useEffect(() => {
    if (
      !isAuthenticated ||
      !mayPersistPrincipalData() ||
      UNTRACKED_PATHS.includes(pathname)
    ) {
      return;
    }

    const currentUrl = pathname + search + hash;
    const claim = claimRouteForTracking(lastTrackedUrlRef.current, currentUrl);
    if (!claim) {
      return;
    }

    const abortController = new AbortController();

    // Claim this route before starting the request. Rendering and backend state
    // updates can occur while the event is in flight; delaying this assignment
    // allows each of those renders to enqueue the same event again.
    lastTrackedUrlRef.current = claim.currentUrl;

    const updateLastVisitedUrl = async () => {
      try {
        await sendEvent(abortController, {
          type: 'update_last_visited_url',
          params: {
            last_visited_url: currentUrl,
          },
        });
      } catch (error) {
        if (lastTrackedUrlRef.current === claim.currentUrl) {
          lastTrackedUrlRef.current = claim.previousUrl;
        }
        console.error(
          'RouteTracker: Failed to update last visited URL:',
          error
        );
      }
    };

    updateLastVisitedUrl();
  }, [hash, isAuthenticated, pathname, search]);

  return <>{children}</>;
}
