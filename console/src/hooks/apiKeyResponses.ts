interface ApiKeyResponseBody {
  data?: unknown;
  key?: string;
  api_key?: string;
  raw_key?: string;
}

interface ApiKeyResponse {
  body?: ApiKeyResponseBody;
  data?: unknown;
  key?: string;
  api_key?: string;
  raw_key?: string;
}

function isApiKeyResponse(value: unknown): value is ApiKeyResponse {
  return typeof value === 'object' && value !== null;
}

export function extractCreatedKey(response: unknown): string | null {
  if (!isApiKeyResponse(response)) {
    return null;
  }

  const candidates = [
    response.key,
    response.api_key,
    response.raw_key,
    response.body?.key,
    response.body?.api_key,
    response.body?.raw_key,
    response.body?.data,
    response.data,
  ];

  for (const candidate of candidates) {
    if (typeof candidate === 'string' && candidate.length > 0) {
      return candidate;
    }
    if (typeof candidate === 'object' && candidate !== null) {
      const payload = candidate as Record<string, unknown>;
      for (const keyName of ['key', 'api_key', 'raw_key']) {
        const value = payload[keyName];
        if (typeof value === 'string' && value.length > 0) {
          return value;
        }
      }
    }
  }

  return null;
}
