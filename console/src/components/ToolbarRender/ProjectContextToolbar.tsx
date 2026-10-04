import { useCurrentConsoleZoneObjectByPath } from '../../hooks/useCurrentConsoleZoneObjectByPath';
import { useConsoleStore } from '../../store/consoleStore';
import { useActiveProjectId } from '../../projects/useActiveProjectId';
import { projectScreenContext } from '../../projects/projectScreenContext';
import { PROJECT_SELECTION_QUERY_KEY } from '../../projects/activeProject';
import {
  isLocalConsoleRoute,
  isVisibleConsoleItem,
} from '../../utils/consoleNavigation';
import ProjectContextLabel from '../ProjectContextLabel';
import { ZONE_TYPES } from '../../enums/ZoneTypes';
import { useLocation } from 'react-router-dom';

export default function ProjectContextToolbar() {
  const item = useCurrentConsoleZoneObjectByPath();
  const { feature, projectScoped, selection } = projectScreenContext(item);
  const projectId = useActiveProjectId();
  const { pathname } = useLocation();
  const security =
    pathname === '/security' ||
    pathname.startsWith('/security/') ||
    /^\/platform\/(users|roles|user-roles|secured-objects|applications|api-keys)(\/|$)/.test(
      pathname
    );
  const zones = useConsoleStore((state) => state.consoleMetadata.zones);
  const projects = zones
    ?.filter(
      (zone) =>
        zone.zone_type_id === ZONE_TYPES.ZONE_NAV_1 ||
        zone.zone_type_id === ZONE_TYPES.ZONE_NAV_2
    )
    .flatMap((zone) => zone.console_zone_objects)
    .find(
      (entry) =>
        (entry.component_key_name === 'projects' ||
          entry.embedded_path === 'projects') &&
        isVisibleConsoleItem(entry) &&
        isLocalConsoleRoute(entry.route_path)
    );
  const route = projects?.route_path;
  const destination =
    route && projectScoped
      ? `${route}${route.includes('?') ? '&' : '?'}${new URLSearchParams({ [PROJECT_SELECTION_QUERY_KEY]: feature })}`
      : route;

  if (security || (!projectScoped && !selection)) {
    return (
      <div
        className="shrink-0 rounded border border-white/25 bg-white/5 px-3 py-2 text-sm text-white"
        aria-label="Current scope"
      >
        {security
          ? 'Security — scope shown in each view'
          : 'Platform — All projects'}
      </div>
    );
  }
  return (
    <div
      className="flex shrink-0 items-center gap-3 rounded border border-white/25 bg-white/5 px-3 py-2 text-white"
      aria-label="Current project"
    >
      <ProjectContextLabel projectId={projectId} />
      {!projectId && destination && (
        <a
          href={destination}
          className="text-xs underline underline-offset-4 hover:text-orange-300"
          aria-label="Select a project"
        >
          Select ▾
        </a>
      )}
    </div>
  );
}
