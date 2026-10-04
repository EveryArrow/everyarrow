import {
  useNavigate,
  useParams,
  useLocation,
  useSearchParams,
} from 'react-router-dom';
import { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';
import { ZONE_TYPES } from '../enums/ZoneTypes';
import {
  getConsoleProductModuleForPath,
  isProjectScopedConsolePath,
  normalizeConsoleFeaturePath,
} from '../modules/consoleModules';
import { getIcon } from '../utils';
import {
  buildProjectConsoleRoute,
  rememberActiveProject,
} from '../projects/activeProject';
import { useActiveProjectId } from '../projects/useActiveProjectId';
import { isLocalConsoleRoute } from '../utils/consoleNavigation';

interface MenuItemProps {
  consoleZoneObject: ConsoleZoneObjectModel;
  zoneTypeId: string | number;
}

const MenuItem = ({ consoleZoneObject, zoneTypeId }: MenuItemProps) => {
  const { firstNav, secondNav } = useParams();
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const location = useLocation();
  const rememberedProjectId = useActiveProjectId();

  const path = consoleZoneObject.embedded_path;
  const productModule = getConsoleProductModuleForPath(path);
  const subtitle = consoleZoneObject.navigation_subtitle ?? productModule?.displayName;
  const IconComponent = getIcon(consoleZoneObject?.ui_icon || 'MdInfo');

  const isActive = (() => {
    if (isLocalConsoleRoute(consoleZoneObject.route_path)) {
      const target = new URL(
        consoleZoneObject.route_path,
        window.location.origin
      );
      if (zoneTypeId === ZONE_TYPES.ZONE_NAV_2)
        return (
          target.pathname === location.pathname &&
          Array.from(target.searchParams).every(
            ([key, value]) => searchParams.get(key) === value
          )
        );
    }
    if (zoneTypeId == ZONE_TYPES.ZONE_NAV_1) {
      return (
        normalizeConsoleFeaturePath(path) ===
        normalizeConsoleFeaturePath(firstNav)
      );
    }

    if (consoleZoneObject.active_search_params) {
      return Object.entries(consoleZoneObject.active_search_params).every(
        ([key, value]) => searchParams.get(key) === value
      );
    }

    return (
      normalizeConsoleFeaturePath(path) ===
      normalizeConsoleFeaturePath(secondNav)
    );
  })();

  const handleNavigate = (path: string | undefined | null) => {
    if (
      !consoleZoneObject.route_path &&
      zoneTypeId == ZONE_TYPES.ZONE_NAV_1 &&
      isProjectScopedConsolePath(path)
    ) {
      const projectId =
        (firstNav === 'projects' ? secondNav : undefined) ||
        rememberedProjectId;

      if (!projectId || !path) {
        navigate('/projects');
        return;
      }

      rememberActiveProject(projectId);
      navigate(buildProjectConsoleRoute(path, projectId));
      return;
    }

    let newPath = '';
    if (zoneTypeId == ZONE_TYPES.ZONE_NAV_1) {
      newPath += `/${path}`;
    } else if (zoneTypeId == ZONE_TYPES.ZONE_NAV_2) {
      if (consoleZoneObject.route_override) {
        newPath += `/${firstNav}${consoleZoneObject.route_override}`;
      } else {
        newPath += `/${firstNav}/${path}`;
      }
    }

    if (consoleZoneObject.route_path) {
      if (!isLocalConsoleRoute(consoleZoneObject.route_path)) return;
      newPath = consoleZoneObject.route_path;
    }

    if (
      isProjectScopedConsolePath(path) ||
      (zoneTypeId == ZONE_TYPES.ZONE_NAV_2 &&
        isProjectScopedConsolePath(firstNav))
    ) {
      const projectId =
        searchParams.get('project_id') ||
        (firstNav === 'projects' ? secondNav : undefined) ||
        rememberedProjectId;
      if (!projectId) {
        navigate('/projects');
        return;
      }
      const target = new URL(newPath, window.location.origin);
      target.searchParams.set('project_id', projectId);
      newPath = `${target.pathname}${target.search}`;
    }

    if (newPath !== `${location.pathname}${location.search}`) {
      navigate(newPath);
    }
  };

  return (
    <div
      className="cursor-pointer"
      onClick={() => handleNavigate(path)}
      title={
        subtitle
          ? `${consoleZoneObject.name} — ${subtitle}`
          : consoleZoneObject.name
      }
    >
      <div
        className={`p-2 rounded-lg flex items-center hover:bg-menu-item ${
          isActive ? 'bg-menu-item text-white' : 'text-menu-item'
        } ${zoneTypeId === ZONE_TYPES.ZONE_NAV_2 ? 'flex-row gap-2' : 'flex-col text-center'}`}
      >
        {IconComponent ? (
          <IconComponent className="text-2xl" />
        ) : (
          <span className="material-icons">apps</span>
        )}
        <span className="font-bold text-xs">{consoleZoneObject.name}</span>
        {subtitle && zoneTypeId === ZONE_TYPES.ZONE_NAV_1 && (
          <span className="text-[9px] leading-none text-slate-300">
            {subtitle}
          </span>
        )}
      </div>
    </div>
  );
};
export default MenuItem;
