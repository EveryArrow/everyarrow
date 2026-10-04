const GENERATED_ROUTE_PREFIX = '/foundry/generated';

export function foundryEndpointWorkspaceUrl(projectId: string, endpointId: string): string {
  return `/foundry?${new URLSearchParams({
    view: 'endpoint', project_id: projectId, projectId, endpointId,
  })}`;
}

function slugifyRouteSegment(value: string) {
  return value
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9-]+/g, '-')
    .replace(/-+/g, '-')
    .replace(/^-+|-+$/g, '') || 'generated';
}

export function buildFoundryProjectRoutePrefix(projectId: string, projectName: string) {
  const projectKey = `${projectName}_${projectId.slice(0, 8)}`;
  return `${GENERATED_ROUTE_PREFIX}/${slugifyRouteSegment(projectKey)}`;
}

export function normalizeFoundryRoutePath(routePath: string, _projectRoutePrefix: string) {
  // Persisted endpoint and collection routes are authoritative, including older published URLs.
  void _projectRoutePrefix;
  return `/${routePath.trim().replace(/^\/+/, '')}`;
}

function normalizePostmanUrl(url: unknown, projectRoutePrefix: string): unknown {
  const baseUrlMarker = '{{baseUrl}}';
  const normalizeRawUrl = (rawUrl: string) => {
    if (!rawUrl.startsWith(baseUrlMarker)) {
      return rawUrl;
    }
    return `${baseUrlMarker}${normalizeFoundryRoutePath(
      rawUrl.slice(baseUrlMarker.length),
      projectRoutePrefix
    )}`;
  };

  if (typeof url === 'string') {
    return normalizeRawUrl(url);
  }
  if (!url || typeof url !== 'object') {
    return url;
  }

  const normalizedUrl = url as Record<string, unknown>;
  if (
    typeof normalizedUrl.raw === 'string' &&
    normalizedUrl.raw.startsWith(baseUrlMarker)
  ) {
    const raw = normalizeRawUrl(normalizedUrl.raw);
    normalizedUrl.raw = raw;
    const path = raw.slice(baseUrlMarker.length).split(/[?#]/, 1)[0].replace(/^\/+/, '');
    normalizedUrl.path = path.split('/');
  }
  return normalizedUrl;
}

export function normalizeFoundryPostmanCollection<T>(
  collection: T,
  projectRoutePrefix: string
): T {
  const normalized = structuredClone(collection);

  const visitItems = (items: unknown) => {
    if (!Array.isArray(items)) {
      return;
    }
    for (const item of items) {
      if (!item || typeof item !== 'object') {
        continue;
      }
      const record = item as Record<string, unknown>;
      if (record.request && typeof record.request === 'object') {
        const request = record.request as Record<string, unknown>;
        request.url = normalizePostmanUrl(request.url, projectRoutePrefix);
      }
      visitItems(record.item);
    }
  };

  if (normalized && typeof normalized === 'object') {
    visitItems((normalized as Record<string, unknown>).item);
  }
  return normalized;
}
