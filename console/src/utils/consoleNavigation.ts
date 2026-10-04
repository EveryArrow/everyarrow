import type { ConsoleZoneObjectModel } from '../models/ConsoleZoneObjectModel';
import {
  compareConsoleNavigationItems,
  isConsoleZoneObjectVisibleForCurrentSurface,
  normalizeConsoleFeaturePath,
} from '../modules/consoleModules';

export function uniqueConsoleNavigationItems(items: ConsoleZoneObjectModel[]) {
  const seen = new Set<string>();
  return items.filter((item) => {
    // Distinct canonical items may intentionally point to the same registered page.
    const key =
      item.id == null
        ? normalizeConsoleFeaturePath(item.embedded_path || item.name || '')
        : String(item.id);
    if (!key || seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

export interface ConsoleNavigationNode {
  item: ConsoleZoneObjectModel;
  children: ConsoleNavigationNode[];
}

export const isNavigationGroup = (item: ConsoleZoneObjectModel) =>
  item.target_kind === 'NAVIGATION_GROUP';

export const isVisibleConsoleItem = (item: ConsoleZoneObjectModel) =>
  item.authorization_audit?.allowed !== false &&
  isConsoleZoneObjectVisibleForCurrentSurface(item);

// Only reachable, authorized descendants participate. Orphans and cycles fail closed.
export function buildConsoleNavigation(
  items: ConsoleZoneObjectModel[],
  parentId: ConsoleZoneObjectModel['id'],
  ancestors: Set<ConsoleZoneObjectModel['id']> = new Set()
): ConsoleNavigationNode[] {
  if (parentId == null || ancestors.has(parentId)) return [];
  const visited = new Set(ancestors).add(parentId);
  return items
    .filter(
      (item) =>
        item.id != null &&
        item.parent_id === parentId &&
        !visited.has(item.id) &&
        isVisibleConsoleItem(item)
    )
    .sort(compareConsoleNavigationItems)
    .flatMap((item) => {
      const children = buildConsoleNavigation(items, item.id, visited);
      return isNavigationGroup(item) && children.length === 0
        ? []
        : [{ item, children }];
    });
}

export function firstNavigationLeaf(
  nodes: ConsoleNavigationNode[]
): ConsoleZoneObjectModel | undefined {
  for (const node of nodes) {
    if (!isNavigationGroup(node.item)) return node.item;
    const leaf = firstNavigationLeaf(node.children);
    if (leaf) return leaf;
  }
  return undefined;
}

export function navigationAncestors(
  items: ConsoleZoneObjectModel[],
  item: ConsoleZoneObjectModel
): ConsoleZoneObjectModel[] {
  const result: ConsoleZoneObjectModel[] = [];
  const visited = new Set<ConsoleZoneObjectModel['id']>();
  let current: ConsoleZoneObjectModel | undefined = item;
  while (current?.id != null && !visited.has(current.id)) {
    result.push(current);
    visited.add(current.id);
    const parentId: ConsoleZoneObjectModel['parent_id'] = current.parent_id;
    current =
      parentId == null
        ? undefined
        : items.find((candidate) => candidate.id === parentId);
  }
  return result;
}

export function isLocalConsoleRoute(route?: string | null): route is string {
  return Boolean(
    route?.startsWith('/') &&
    !route.startsWith('//') &&
    !route.includes('\\') &&
    !Array.from(route).some((character) => character.charCodeAt(0) < 32)
  );
}

export function mergeConsoleRouteQuery(route: string, search: string): string {
  const target = new URL(route, 'https://console.invalid');
  new URLSearchParams(search).forEach((value, key) => {
    if (!target.searchParams.has(key)) target.searchParams.append(key, value);
  });
  return `${target.pathname}${target.search}${target.hash}`;
}

export function findNavigationRoute(
  items: ConsoleZoneObjectModel[],
  pathname: string,
  search: string
) {
  const query = new URLSearchParams(search);
  const matches = (route: string) => {
    if (!isLocalConsoleRoute(route)) return false;
    const url = new URL(route, 'https://console.invalid');
    return (
      url.pathname === pathname &&
      Array.from(url.searchParams).every(
        ([key, value]) => query.get(key) === value
      )
    );
  };
  // Query-specific historical links take precedence over a group's bare route.
  return (
    items.find((item) =>
      item.route_aliases?.some((route) => route.includes('?') && matches(route))
    ) ??
    items.find((item) => item.route_path && matches(item.route_path)) ??
    items.find((item) => item.route_aliases?.some(matches))
  );
}
