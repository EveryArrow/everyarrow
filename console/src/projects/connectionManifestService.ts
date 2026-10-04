import { sendEvent } from '../hooks/useBackend';
import { unwrapResponse } from '../utils/unwrapResponse';

export type ConnectionManifestValue =
  | string
  | number
  | boolean
  | { $env: string };

export interface ConnectionManifestRecord {
  name: string;
  serverType: string;
  connectionDetails: Record<string, ConnectionManifestValue>;
}

export interface ConnectionManifest {
  schemaVersion: 1;
  connections: ConnectionManifestRecord[];
}

export type ConnectionManifestAction =
  | 'create'
  | 'update'
  | 'unchanged'
  | 'conflict';

export interface ConnectionManifestResultRecord {
  name: string;
  serverType: string;
  action: ConnectionManifestAction;
  connectionId?: number;
}

export interface ConnectionManifestResult {
  status: 'success' | 'error';
  valid: boolean;
  applied: boolean;
  correlationId: string;
  connections: ConnectionManifestResultRecord[];
  errors: string[];
}

export const parseConnectionManifest = (text: string): ConnectionManifest => {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    throw new Error('The selected file is not valid JSON.');
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    throw new Error('The connection manifest must be a JSON object.');
  }
  return parsed as ConnectionManifest;
};

const resultFromResponse = (response: unknown): ConnectionManifestResult => {
  const result = unwrapResponse(response);
  if (!result || typeof result !== 'object' || Array.isArray(result)) {
    throw new Error('Connection manifest service returned an invalid result.');
  }
  const candidate = result as Partial<ConnectionManifestResult>;
  if (
    typeof candidate.valid !== 'boolean' ||
    typeof candidate.applied !== 'boolean' ||
    !Array.isArray(candidate.connections) ||
    !Array.isArray(candidate.errors)
  ) {
    throw new Error(
      'Connection manifest service returned an incomplete result.'
    );
  }
  return candidate as ConnectionManifestResult;
};

export const importConnectionManifest = async (
  projectId: string,
  manifest: ConnectionManifest
): Promise<ConnectionManifestResult> =>
  resultFromResponse(
    await sendEvent(new AbortController(), {
      type: 'import_connection_manifest',
      params: { project_id: projectId, manifest },
    })
  );
