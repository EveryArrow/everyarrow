import { Navigate, useLocation } from 'react-router-dom';
import { useConsoleStore } from '../store/consoleStore';
import { useCurrentConsoleZoneObjectByPath } from '../hooks/useCurrentConsoleZoneObjectByPath';
import { ZONE_TYPES } from '../enums/ZoneTypes';
import {
  buildConsoleNavigation,
  firstNavigationLeaf,
  isLocalConsoleRoute,
  mergeConsoleRouteQuery,
} from '../utils/consoleNavigation';
import { isProjectScopedConsolePath } from '../modules/consoleModules';
import { useActiveProjectId } from '../projects/useActiveProjectId';

export default function NavigationLanding() {
  const metadata = useConsoleStore((state) => state.consoleMetadata);
  const current = useCurrentConsoleZoneObjectByPath();
  const location = useLocation();
  const projectId = useActiveProjectId();
  const items =
    metadata.zones?.find((zone) => zone.zone_type_id === ZONE_TYPES.ZONE_NAV_2)
      ?.console_zone_objects ?? [];
  const leaf = firstNavigationLeaf(buildConsoleNavigation(items, current?.id));
  if (!leaf || !isLocalConsoleRoute(leaf.route_path)) {
    return <p className="p-6">No pages are available for your access.</p>;
  }
  const query = new URLSearchParams(location.search);
  if (
    isProjectScopedConsolePath(leaf.embedded_path) &&
    !query.has('project_id') &&
    projectId
  ) {
    query.set('project_id', projectId);
  }
  return (
    <Navigate
      to={mergeConsoleRouteQuery(leaf.route_path, query.toString())}
      replace
    />
  );
}
