import { buildFoundryRequestUrl, type FoundryQueryParameter } from './foundryRequest';

export interface FoundryRequestHeader {
  key?: string;
  value?: string;
  disabled?: boolean;
}

export interface FoundryBrowserRequest {
  url: string;
  method: string;
  queryParameters: FoundryQueryParameter[];
  headers: FoundryRequestHeader[];
  apiKey: string;
  body?: string;
}

export interface FoundryBrowserResponse {
  url: string;
  status: number;
  statusText: string;
  body: string;
  ms: number;
}

/** Execute the same generated HTTP contract for manual requests and result pages. */
export async function sendFoundryRequest(
  request: FoundryBrowserRequest,
  signal?: AbortSignal,
): Promise<FoundryBrowserResponse> {
  const url = buildFoundryRequestUrl(request.url, request.queryParameters);
  if (/\{\{[^}]+\}\}/.test(url) || request.queryParameters.some(parameter =>
    !parameter.disabled && /\{\{[^}]+\}\}/.test(parameter.value))) {
    throw new Error('Fill in the request URL and enabled query parameter values before sending.');
  }
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  for (const header of request.headers) {
    if (header.disabled) continue;
    const key = typeof header.key === 'string' ? header.key.trim() : '';
    const value = typeof header.value === 'string' ? header.value.trim() : '';
    // Unresolved collection placeholders must not override browser authentication.
    if (key && value && !/\{\{[^}]+\}\}/.test(value)) headers[key] = value;
  }
  if (request.apiKey) headers['x-api-key'] = request.apiKey;
  const started = Date.now();
  const response = await fetch(url, {
    method: request.method,
    headers,
    ...(signal ? { signal } : {}),
    ...(request.method !== 'GET' && request.method !== 'HEAD' && request.body
      ? { body: request.body } : {}),
  });
  const body = await response.text();
  return { url, status: response.status, statusText: response.statusText, body, ms: Date.now() - started };
}
