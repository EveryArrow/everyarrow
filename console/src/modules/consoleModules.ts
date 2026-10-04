import type {
  ConsoleZoneObjectCapability,
  ConsoleZoneObjectModel,
} from '../models/ConsoleZoneObjectModel';
import { getOptionalRuntimeConfig } from '../config/runtimeConfig';

export type ConsoleProductModuleId =
  | 'event-manager'
  | 'dittoe-engine'
  | 'security'
  | 'perch'
  | 'operations';

export type ConsolePluginSurfaceId =
  | 'everyarrow-public'
  | 'everyarrow-internal';

export interface ConsoleProductModule {
  id: ConsoleProductModuleId;
  displayName: string;
  shortName: string;
  description: string;
}

export interface ConsoleFeatureDefinition {
  path: string;
  moduleId: ConsoleProductModuleId;
  scope: 'global' | 'project';
  isAuthProtected: boolean;
  capability?: ConsoleZoneObjectCapability;
}

export const DEFAULT_CONSOLE_PLUGIN_SURFACE: ConsolePluginSurfaceId =
  'everyarrow-public';

// Keep the implementation available while the product surface is paused.
export const MODELS_FEATURE_ENABLED = false;

const FEATURE_PATH_ALIASES: Record<string, string> = {
  project: 'projects',
  'event-manager': 'connections',
  connection: 'connections',
  model: 'models',
  'data-models': 'models',
  'api-builder': 'foundry',
  dittoe: 'pipelines',
  perch: 'analyze',
};

const LEGACY_CONSOLE_ROUTE_ALIASES: Record<string, string> = {
  '/dashboard': '/pipelines',
  '/dittoe/dashboard': '/pipelines',
  '/dittoe/pipelines': '/pipelines',
  '/dittoe/orchestrations': '/pipelines?workspace_tab=orchestration',
  '/model/models': '/projects',
  '/model/prompts': '/projects',
  '/model/evaluations': '/projects',
  '/foundry/plugins': '/foundry',
  '/foundry/functions': '/foundry',
  '/perch/dashboard': '/analyze?view=dashboard',
  '/perch/reports': '/analyze?view=calendar',
  '/perch/logs': '/analyze?view=job-data',
};

export const CONSOLE_PRODUCT_MODULES: Record<
  ConsoleProductModuleId,
  ConsoleProductModule
> = {
  'event-manager': {
    id: 'event-manager',
    displayName: 'Event Manager',
    shortName: 'Event',
    description:
      'Service-call routing, generated APIs, connections, and registries.',
  },
  'dittoe-engine': {
    id: 'dittoe-engine',
    displayName: 'DITTOE Engine',
    shortName: 'DITTOE',
    description: 'Pipeline design, orchestration, execution, and runtime flow.',
  },
  security: {
    id: 'security',
    displayName: 'Security',
    shortName: 'Security',
    description: 'Identity, access, roles, application security, and API keys.',
  },
  perch: {
    id: 'perch',
    displayName: 'Perch',
    shortName: 'Perch',
    description: 'Operational telemetry, execution visibility, and analysis.',
  },
  operations: {
    id: 'operations',
    displayName: 'Operations',
    shortName: 'Ops',
    description:
      'Release checks, promotion gates, and application health validation.',
  },
};

export const CONSOLE_FEATURES: ConsoleFeatureDefinition[] = [
  ...['executions', 'logs', 'dashboard'].map((path) => ({
    path,
    moduleId: 'perch' as const,
    scope: 'project' as const,
    isAuthProtected: true,
  })),
  {
    path: 'projects',
    moduleId: 'event-manager',
    scope: 'global',
    isAuthProtected: true,
  },
  {
    path: 'connections',
    moduleId: 'event-manager',
    scope: 'project',
    isAuthProtected: true,
  },
  {
    path: 'foundry',
    moduleId: 'event-manager',
    scope: 'project',
    isAuthProtected: true,
  },
  {
    path: 'pipelines',
    moduleId: 'dittoe-engine',
    scope: 'project',
    isAuthProtected: true,
  },
  {
    path: 'orchestrations',
    moduleId: 'dittoe-engine',
    scope: 'project',
    isAuthProtected: true,
  },
  {
    path: 'security',
    moduleId: 'security',
    scope: 'global',
    isAuthProtected: true,
  },
  {
    path: 'secured-objects',
    moduleId: 'security',
    scope: 'global',
    isAuthProtected: true,
  },
  {
    path: 'api-keys',
    moduleId: 'security',
    scope: 'global',
    isAuthProtected: true,
  },
  {
    path: 'users',
    moduleId: 'security',
    scope: 'global',
    isAuthProtected: true,
  },
  {
    path: 'roles',
    moduleId: 'security',
    scope: 'global',
    isAuthProtected: true,
  },
  {
    path: 'applications',
    moduleId: 'security',
    scope: 'global',
    isAuthProtected: true,
  },
  {
    path: 'analyze',
    moduleId: 'perch',
    scope: 'project',
    isAuthProtected: true,
  },
  {
    path: 'operations',
    moduleId: 'operations',
    scope: 'global',
    isAuthProtected: true,
    capability: {
      kind: 'operation-check',
      serviceType: 'ea_operations.tools.run',
      defaultParams: {
        toolId: 'bugstomper.console.contract',
      },
    },
  },
];

const FEATURE_BY_PATH = new Map(
  CONSOLE_FEATURES.map((feature) => [feature.path, feature])
);

export const normalizeConsoleFeaturePath = (value?: string | null) => {
  const normalized = (value || '')
    .trim()
    .toLowerCase()
    .replace(/^\/+|\/+$/g, '')
    .replace(/[_\s]+/g, '-')
    .replace(/-+/g, '-');
  return FEATURE_PATH_ALIASES[normalized] || normalized;
};

export const normalizeConsoleRoutePath = (value?: string | null) => {
  if (!value) return value;

  const [pathAndQuery, hash = ''] = value.split('#', 2);
  const [pathname, query = ''] = pathAndQuery.split('?', 2);
  const normalizedPathname = `/${pathname
    .trim()
    .toLowerCase()
    .replace(/^\/+|\/+$/g, '')}`;
  const canonicalRoute = LEGACY_CONSOLE_ROUTE_ALIASES[normalizedPathname];

  if (!canonicalRoute) return value;

  const routeWithQuery =
    query && !canonicalRoute.includes('?')
      ? `${canonicalRoute}?${query}`
      : canonicalRoute;
  return hash ? `${routeWithQuery}#${hash}` : routeWithQuery;
};

export function getCurrentConsolePluginSurface(): ConsolePluginSurfaceId {
  const configuredSurface = (
    (typeof window !== 'undefined' &&
      getOptionalRuntimeConfig('VITE_EVENT_MANAGER_SURFACE')) ||
    import.meta.env.VITE_EVENT_MANAGER_SURFACE ||
    ''
  ).trim();

  return configuredSurface === 'everyarrow-internal'
    ? 'everyarrow-internal'
    : DEFAULT_CONSOLE_PLUGIN_SURFACE;
}

export function findConsoleFeatureByPath(path?: string | null) {
  return FEATURE_BY_PATH.get(normalizeConsoleFeaturePath(path)) ?? null;
}

export function isConsoleZoneObjectVisibleForCurrentSurface(
  item: ConsoleZoneObjectModel
) {
  const surfaces = item.surfaces;
  return (
    !surfaces ||
    surfaces.length === 0 ||
    surfaces.includes(getCurrentConsolePluginSurface())
  );
}

export function isProjectScopedConsolePath(path?: string | null) {
  return findConsoleFeatureByPath(path)?.scope === 'project';
}

export function isConsoleZoneObjectVisibleInPrimaryNavigation(
  item: ConsoleZoneObjectModel
) {
  return isConsoleZoneObjectVisibleForCurrentSurface(item);
}

export function getConsoleProductModuleForPath(path?: string | null) {
  const feature = findConsoleFeatureByPath(path);
  return feature ? CONSOLE_PRODUCT_MODULES[feature.moduleId] : null;
}

export const getConsoleMenuOrder = (item: ConsoleZoneObjectModel) =>
  item.menu_order ?? Number.MAX_SAFE_INTEGER;

export function compareConsoleNavigationItems(
  left: ConsoleZoneObjectModel,
  right: ConsoleZoneObjectModel
) {
  const orderDifference =
    getConsoleMenuOrder(left) - getConsoleMenuOrder(right);
  if (orderDifference !== 0) {
    return orderDifference;
  }

  const nameDifference = (left.name ?? '').localeCompare(right.name ?? '');
  if (nameDifference !== 0) {
    return nameDifference;
  }

  return String(left.id ?? '').localeCompare(String(right.id ?? ''));
}
