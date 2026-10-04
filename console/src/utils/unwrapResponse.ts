export function unwrapResponse(res: unknown): unknown {
  let current = res;

  while (current && typeof current === 'object' && !Array.isArray(current)) {
    const record = current as Record<string, unknown>;

    if (typeof record.data === 'string') {
      try {
        current = JSON.parse(record.data);
        continue;
      } catch {
        current = record.data;
        continue;
      }
    }

    if (record.data !== undefined) {
      current = record.data;
      continue;
    }

    const body = record.body;
    if (typeof body === 'string') {
      try {
        current = JSON.parse(body);
        continue;
      } catch {
        current = body;
        continue;
      }
    }

    if (body && typeof body === 'object') {
      const bodyRecord = body as Record<string, unknown>;

      if (typeof bodyRecord.data === 'string') {
        try {
          current = JSON.parse(bodyRecord.data);
          continue;
        } catch {
          current = bodyRecord.data;
          continue;
        }
      }

      if (bodyRecord.data !== undefined) {
        current = bodyRecord.data;
        continue;
      }
    }

    break;
  }

  if (typeof current === 'string') {
    try {
      return JSON.parse(current);
    } catch {
      return current;
    }
  }

  return current;
}

const getResponseErrorMessage = (value: unknown): string | null => {
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    return null;
  }

  const record = value as Record<string, unknown>;
  for (const key of ['error', 'message']) {
    if (typeof record[key] === 'string' && record[key].trim()) {
      return record[key].trim();
    }
  }

  return getResponseErrorMessage(record.body);
};

export function unwrapArrayResponse<T>(
  response: unknown,
  operation: string
): T[] {
  const value = unwrapResponse(response);
  if (Array.isArray(value)) {
    return value as T[];
  }

  const detail =
    getResponseErrorMessage(value) ?? getResponseErrorMessage(response);
  throw new Error(
    detail
      ? `${operation} failed: ${detail}`
      : `${operation} returned an invalid response.`
  );
}
