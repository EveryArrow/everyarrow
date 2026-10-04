import { useEffect, useMemo } from 'react';
import ZoneRender from '../ZoneRender';
import ContentRender from '../ContentRender';
import { ConsoleZoneModel } from '../../models/ConsoleZoneModel';
import { ZONE_TYPES } from '../../enums/ZoneTypes';
import { generateZoneLayout, getZoneItemFromPath } from '../../utils';
import './index.css';
import ToolbarRender from '../ToolbarRender';
import { useAppStore } from '../../store/appStore';
import { useLocation, useNavigate, useParams } from 'react-router-dom';
import { useDevModeStore } from '../../store/devModeStore';
import { useZoneStore } from '../../store/useZoneStore';
import { useCurrentConsoleZoneObjectByPath } from '../../hooks/useCurrentConsoleZoneObjectByPath';
import _ from 'lodash';
import {
  findNavigationRoute,
  navigationAncestors,
  isLocalConsoleRoute,
  mergeConsoleRouteQuery,
} from '../../utils/consoleNavigation';

interface ZoneGeneratorProps {
  zoneMetadata: ConsoleZoneModel[] | undefined;
}

const ZoneGenerator = ({ zoneMetadata }: ZoneGeneratorProps) => {
  const params = useParams();
  const updateSelectedFirstNav = useAppStore(
    (state) => state.updateSelectedFirstNav
  );
  const selectedFirstNav = useAppStore((state) => state.selectedFirstNav);
  const isBuilder = useDevModeStore((state) => state.isBuilder);
  const layoutConfig = useZoneStore((state) => state.layoutConfig);
  const updateLayoutConfig = useZoneStore((state) => state.updateLayoutConfig);
  const currentConsoleZoneObjectByPath = useCurrentConsoleZoneObjectByPath();
  const navigate = useNavigate();
  const location = useLocation();
  const selectedFirstNavId = selectedFirstNav?.id;
  const navigationItems = useMemo(
    () =>
      zoneMetadata
        ?.filter(
          (zone) =>
            zone.zone_type_id === ZONE_TYPES.ZONE_NAV_1 ||
            zone.zone_type_id === ZONE_TYPES.ZONE_NAV_2
        )
        .flatMap((zone) => zone.console_zone_objects) ?? [],
    [zoneMetadata]
  );
  const routeItem = useMemo(
    () =>
      findNavigationRoute(navigationItems, location.pathname, location.search),
    [navigationItems, location.pathname, location.search]
  );

  const resolvedFirstNavItem = useMemo(() => {
    if (!params.firstNav || !zoneMetadata) {
      return null;
    }

    const item =
      routeItem ?? getZoneItemFromPath(zoneMetadata, params.firstNav);
    if (!item) return null;
    return navigationAncestors(navigationItems, item).slice(-1)[0] ?? item;
  }, [params.firstNav, zoneMetadata, routeItem, navigationItems]);

  const resolvedLayoutConfig = useMemo(() => {
    let zoneLayout = generateZoneLayout(zoneMetadata, isBuilder);

    if (params.firstNav) {
      const nav2Zone = zoneMetadata?.find(
        (zone) => zone.zone_type_id === ZONE_TYPES.ZONE_NAV_2
      );
      const hasSelectedNav2Items =
        resolvedFirstNavItem?.id != null &&
        (nav2Zone?.console_zone_objects ?? []).some(
          (item) => item.parent_id === resolvedFirstNavItem.id
        );

      zoneLayout = {
        ...zoneLayout,
        hasNav2: hasSelectedNav2Items,
      };
    } else {
      zoneLayout = {
        ...zoneLayout,
        hasNav2: false,
      };
    }

    if (currentConsoleZoneObjectByPath?.layout_override) {
      zoneLayout = {
        ...zoneLayout,
        ...currentConsoleZoneObjectByPath.layout_override,
      };
    }

    return zoneLayout;
  }, [
    currentConsoleZoneObjectByPath?.layout_override,
    isBuilder,
    params.firstNav,
    resolvedFirstNavItem?.id,
    zoneMetadata,
  ]);
  const showShellToolbar = resolvedLayoutConfig.hasToolbar;
  const showSecondaryNav =
    layoutConfig.hasNav2 &&
    Object.keys(selectedFirstNav).length > 0 &&
    Boolean(params.firstNav);

  useEffect(() => {
    if (!params.firstNav) {
      if (selectedFirstNavId != null) {
        updateSelectedFirstNav({});
      }
      return;
    }

    if (resolvedFirstNavItem == null) {
      navigate('/404');
      return;
    }

    // Canonical destinations and historical aliases come from the zone item.
    const destination =
      routeItem ??
      (!params.secondNav
        ? getZoneItemFromPath(zoneMetadata ?? [], params.firstNav)
        : null);
    if (
      destination &&
      isLocalConsoleRoute(destination.route_path) &&
      destination.route_path !== location.pathname
    ) {
      navigate(
        mergeConsoleRouteQuery(destination.route_path, location.search),
        { replace: true }
      );
      return;
    }

    if (resolvedFirstNavItem.id !== selectedFirstNavId) {
      updateSelectedFirstNav(resolvedFirstNavItem);
    }
  }, [
    navigate,
    params.firstNav,
    params.secondNav,
    location.pathname,
    location.search,
    resolvedFirstNavItem,
    routeItem,
    zoneMetadata,
    selectedFirstNavId,
    updateSelectedFirstNav,
  ]);

  useEffect(() => {
    if (!_.isEqual(layoutConfig, resolvedLayoutConfig)) {
      updateLayoutConfig(resolvedLayoutConfig);
    }
  }, [layoutConfig, resolvedLayoutConfig, updateLayoutConfig]);

  return (
    <div id="page" className="flex h-full min-h-0 flex-col md:flex-row">
      {layoutConfig.hasNav1 && (
        <aside className="shrink-0 md:h-full md:w-24">
          <ZoneRender
            zoneMetadata={zoneMetadata}
            zoneTypeId={ZONE_TYPES.ZONE_NAV_1}
          />
        </aside>
      )}
      {showSecondaryNav && (
        <aside className="shrink-0 md:h-full md:w-64">
          <ZoneRender
            zoneMetadata={zoneMetadata}
            zoneTypeId={ZONE_TYPES.ZONE_NAV_2}
          />
        </aside>
      )}
      <div className="flex min-h-0 min-w-0 flex-1 flex-col">
        {showShellToolbar && (
          <div className="shrink-0">
            <ToolbarRender zoneMetadata={zoneMetadata} />
          </div>
        )}
        <main className="min-h-0 min-w-0 flex-1 overflow-auto bg-white">
          <ContentRender />
        </main>
        {layoutConfig.hasFooter && (
          <footer className="footer item shrink-0">
            <p>Footer</p>
          </footer>
        )}
      </div>
    </div>
  );
};

export default ZoneGenerator;
