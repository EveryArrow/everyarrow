import { useMemo } from 'react';
import { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';
import { useConsoleStore } from '../store/consoleStore';
import { findConsoleZoneObjectByPath } from '../utils';
import { useCurrentPath } from './useCurrentPath';
import { useLocation } from 'react-router-dom';
import { findNavigationRoute } from '../utils/consoleNavigation';
import { ZONE_TYPES } from '../enums/ZoneTypes';

export const useCurrentConsoleZoneObjectByPath =
  (): ConsoleZoneObjectModel | null => {
    const currentPath = useCurrentPath();
    const location = useLocation();
    const consoleMetadata = useConsoleStore((state) => state.consoleMetadata);

    return useMemo(
      () =>
        findNavigationRoute(
          consoleMetadata.zones
            ?.filter(
              (zone) =>
                zone.zone_type_id === ZONE_TYPES.ZONE_NAV_1 ||
                zone.zone_type_id === ZONE_TYPES.ZONE_NAV_2
            )
            .flatMap((zone) => zone.console_zone_objects) ?? [],
          location.pathname,
          location.search
        ) ?? findConsoleZoneObjectByPath(consoleMetadata, currentPath),
      [consoleMetadata, currentPath, location.pathname, location.search]
    );
  };
