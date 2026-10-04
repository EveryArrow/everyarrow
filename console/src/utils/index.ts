import _ from 'lodash';
import { ConsoleZoneModel } from '../models/ConsoleZoneModel';
import { ZONE_TYPES } from '../enums/ZoneTypes';
import { ConsoleModel } from '../models/ConsoleModel';
import { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';
import { ConsoleDetailsModel } from '../models/ConsoleDetailsModel';
import { PerchGlobalFilters } from '../models/Perch';
import { normalizePerchFilterValue } from '../models/PerchFilterOptions';
import * as SiIcons from 'react-icons/si';
import * as FaIcons from 'react-icons/fa';
import { IconType } from 'react-icons';
import { Server } from '../models/everyarrow/Server';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';
import { FilterSettings } from '../models/Perch';
import * as MdIcons from 'react-icons/md';
import * as BsIcons from 'react-icons/bs';
import * as LuIcons from 'react-icons/lu';
import * as AiIcons from 'react-icons/ai';
import {
  findConsoleFeatureByPath,
  normalizeConsoleFeaturePath,
} from '../modules/consoleModules';
import { navigationAncestors, isVisibleConsoleItem } from './consoleNavigation';

export const generateZoneLayout = (
  zones: ConsoleZoneModel[] | undefined,
  isBuilder: boolean
) => {
  const layoutConfig = {
    hasNav1: false,
    hasNav2: false,
    hasToolbar: false,
    hasFooter: false,
  };

  if (zones && zones.length > 0) {
    const Nav1Zone = zones.find(
      (zone: ConsoleZoneModel) => zone.zone_name === 'Nav1'
    );
    const Nav2Zone = zones.find(
      (zone: ConsoleZoneModel) => zone.zone_name === 'Nav2'
    );
    const ToolbarZone = zones.find(
      (zone: ConsoleZoneModel) => zone.zone_name === 'Toolbar'
    );
    const FooterZone = zones.find(
      (zone: ConsoleZoneModel) => zone.zone_name === 'Footer'
    );
    if (zones.some((zone: ConsoleZoneModel) => zone.zone_name === 'Nav1')) {
      if (isBuilder || (Nav1Zone && Nav1Zone.console_zone_objects.length > 0)) {
        layoutConfig.hasNav1 = true;
      }
    }
    if (zones.some((zone: ConsoleZoneModel) => zone.zone_name === 'Nav2')) {
      if (isBuilder || (Nav2Zone && Nav2Zone.console_zone_objects.length > 0)) {
        layoutConfig.hasNav2 = true;
      }
    }
    if (zones.some((zone: ConsoleZoneModel) => zone.zone_name === 'Toolbar')) {
      if (
        isBuilder ||
        (ToolbarZone && ToolbarZone.console_zone_objects.length > 0)
      ) {
        layoutConfig.hasToolbar = true;
      }
    }
    if (zones.some((zone: ConsoleZoneModel) => zone.zone_name === 'Footer')) {
      if (
        isBuilder ||
        (FooterZone && FooterZone.console_zone_objects.length > 0)
      ) {
        layoutConfig.hasFooter = true;
      }
    }
  }

  return layoutConfig;
};

export const getZoneFromZoneType = (
  zone: ConsoleZoneModel[] | undefined,
  zoneType: number | string
) => {
  return zone?.find((item) => item.zone_type_id == zoneType);
};

export const getToolbarItems = (
  zone: ConsoleZoneModel[] | undefined,
  firstNav: string | undefined,
  secondNav: string | undefined,
  consoleInfo: ConsoleModel
) => {
  // Actions can share a route with their screen; only navigation items own it.
  const firstNavObj = zone
    ?.find((item) => item.zone_type_id === ZONE_TYPES.ZONE_NAV_1)
    ?.console_zone_objects.find((item) => item.embedded_path === firstNav);
  const navItems =
    zone
      ?.filter(
        (item) =>
          item.zone_type_id === ZONE_TYPES.ZONE_NAV_1 ||
          item.zone_type_id === ZONE_TYPES.ZONE_NAV_2
      )
      .flatMap((item) => item.console_zone_objects) ?? [];
  const secondNavObj =
    firstNavObj &&
    navItems.find(
      (item) =>
        item.embedded_path === secondNav &&
        navigationAncestors(navItems, item).some(
          (parent) => parent.id === firstNavObj.id
        )
    );
  const ancestors = secondNavObj
    ? navigationAncestors(navItems, secondNavObj)
    : firstNavObj
      ? [firstNavObj]
      : [];
  const parentIds = new Set(ancestors.map((item) => item.id));

  const toolbarZone = zone?.find(
    (item) => item.zone_type_id == ZONE_TYPES.ZONE_TOOLBAR
  );

  return toolbarZone?.console_zone_objects.filter(
    (item) =>
      isVisibleConsoleItem(item) &&
      (item.parent_id == null ||
        parentIds.has(item.parent_id) ||
        item.parent_id === consoleInfo?.console_uuid)
  );
};

// eslint-disable-next-line @typescript-eslint/no-explicit-any
export function isJsonString(data: any) {
  try {
    if (typeof data === 'string') {
      JSON.parse(data);
      return true;
    }
  } catch (e) {
    return false;
  }
  return false;
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
export const removeEmptyAndNil = (o: any) =>
  _(o).omit(_.isNil).omit(_.isEmpty).value();

const getConsoleFeatureLookupValue = (item: ConsoleZoneObjectModel) =>
  item.embedded_path || item.name || '';

export const normalizeConsoleNavItem = (
  item: ConsoleZoneObjectModel
): ConsoleZoneObjectModel => {
  const normalizedPath = normalizeConsoleFeaturePath(
    getConsoleFeatureLookupValue(item)
  );
  const feature = findConsoleFeatureByPath(normalizedPath);

  if (!feature) {
    return item;
  }

  return {
    ...item,
    embedded_path: feature.path,
  };
};

export const getZoneItemFromPath = (
  zones: ConsoleZoneModel[],
  path: string
): ConsoleZoneObjectModel | null => {
  const normalizedPath = normalizeConsoleFeaturePath(path);

  for (let i = 0; i < zones.length; i += 1) {
    const zoneItems: ConsoleZoneObjectModel[] = zones[i].console_zone_objects;

    for (let j = 0; j < zoneItems.length; j += 1) {
      const zoneItem: ConsoleZoneObjectModel = zoneItems[j];

      if (
        normalizeConsoleFeaturePath(getConsoleFeatureLookupValue(zoneItem)) ===
        normalizedPath
      ) {
        return normalizeConsoleNavItem(zoneItem);
      }
    }
  }

  return null;
};

export const findConsoleZoneObjectByPath = (
  data: ConsoleDetailsModel,
  embeddedPath: string
): ConsoleZoneObjectModel | null => {
  const normalizedPath = normalizeConsoleFeaturePath(embeddedPath);

  if (data.zones) {
    for (const zone of data.zones) {
      for (const consoleZoneObject of zone.console_zone_objects) {
        if (
          normalizeConsoleFeaturePath(
            getConsoleFeatureLookupValue(consoleZoneObject)
          ) === normalizedPath
        ) {
          return normalizeConsoleNavItem(consoleZoneObject);
        }
      }
    }
  }

  return null;
};

export const getPerchGlobalFiltersParams = (filterSettings: FilterSettings) =>
  ({
    environment: normalizePerchFilterValue(filterSettings.environment),
    system_name: normalizePerchFilterValue(filterSettings.system_name),
    application_name: normalizePerchFilterValue(
      filterSettings.application_name
    ),
    start_time: filterSettings.start_date,
    end_time: filterSettings.end_date,
    hide_internal_traffic: filterSettings.hide_internal_traffic,
  }) as PerchGlobalFilters;

export const getServerIcon = (iconName: string): IconType => {
  const siIcons = SiIcons as Record<string, IconType>;
  const faIcons = FaIcons as Record<string, IconType>;

  if (iconName.startsWith('Si') && siIcons[iconName]) {
    return siIcons[iconName];
  }
  if (iconName.startsWith('Fa') && faIcons[iconName]) {
    return faIcons[iconName];
  }
  // Fallback icon if none match
  return faIcons.FaServer;
};

export const buildServer = (
  supportedServer: SupportedServer,
  name: string,
  connectionDetails: Record<string, string>
): Server => {
  // Build the Server object for testing connection
  const server: Server = {
    id: 0,
    name: name,
    type: supportedServer.type,
    connectionDetails: connectionDetails,
    additionalProperties: {},
  };

  server.connectionDetails[
    supportedServer.type.toLocaleLowerCase().concat('Type')
  ] = supportedServer.name.concat('Server');

  return server;
};

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

export const getIcon = (iconName: string): IconType => {
  const siIcons = SiIcons as Record<string, IconType>;
  const faIcons = FaIcons as Record<string, IconType>;
  const mdIcons = MdIcons as Record<string, IconType>;
  const bsIcons = BsIcons as Record<string, IconType>;
  const luIcons = LuIcons as Record<string, IconType>;
  const aiIcons = AiIcons as Record<string, IconType>;

  if (iconName.startsWith('Si') && siIcons[iconName]) {
    return siIcons[iconName];
  }
  if (iconName.startsWith('Fa') && faIcons[iconName]) {
    return faIcons[iconName];
  }
  if (iconName.startsWith('Md') && mdIcons[iconName]) {
    return mdIcons[iconName];
  }
  if (iconName.startsWith('Bs') && bsIcons[iconName]) {
    return bsIcons[iconName];
  }
  if (iconName.startsWith('Lu') && luIcons[iconName]) {
    return luIcons[iconName];
  }
  if (iconName.startsWith('Ai') && aiIcons[iconName]) {
    return aiIcons[iconName];
  }
  // Fallback icon if none match
  return faIcons.FaServer;
};
