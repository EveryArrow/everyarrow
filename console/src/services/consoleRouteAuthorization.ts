import { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';
import { isVisibleConsoleItem } from '../utils/consoleNavigation';

export type ConsoleRouteAccess = 'allowed' | 'forbidden' | 'not-found';

interface ConsoleRouteAuthorizationInput {
  isRoot: boolean;
  isRegisteredRoute: boolean;
  zoneObject: ConsoleZoneObjectModel | null;
}

export const resolveConsoleRouteAccess = ({
  isRoot,
  isRegisteredRoute,
  zoneObject,
}: ConsoleRouteAuthorizationInput): ConsoleRouteAccess => {
  if (isRoot) {
    return 'allowed';
  }

  if (zoneObject) {
    return !isVisibleConsoleItem(zoneObject) ? 'forbidden' : 'allowed';
  }

  return isRegisteredRoute ? 'forbidden' : 'not-found';
};
