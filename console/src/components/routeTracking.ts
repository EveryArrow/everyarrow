export interface RouteTrackingClaim {
  currentUrl: string;
  previousUrl: string | null;
}

export function claimRouteForTracking(
  trackedUrl: string | null,
  currentUrl: string
): RouteTrackingClaim | null {
  if (trackedUrl === currentUrl) {
    return null;
  }

  return { currentUrl, previousUrl: trackedUrl };
}
