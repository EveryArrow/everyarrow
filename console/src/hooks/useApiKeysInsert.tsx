import { sendEvent } from './useBackend';
import { toast } from 'sonner';
import { extractCreatedKey } from './apiKeyResponses';

interface BackendResponseBody {
  success?: boolean;
  message?: string;
}

interface BackendResponse {
  body?: BackendResponseBody;
}

function isBackendResponse(value: unknown): value is BackendResponse {
  return typeof value === 'object' && value !== null;
}

function assertCreateSucceeded(response: unknown): void {
  if (!isBackendResponse(response)) {
    return;
  }

  if (response.body?.success === false) {
    throw new Error(response.body.message || 'Failed to create API key');
  }
}

function getErrorMessage(error: unknown): string {
  if (error instanceof Error) {
    return error.message;
  }

  if (typeof error === 'string') {
    return error;
  }

  return 'Unknown error';
}

export const insertApiKey = async (name: string): Promise<string | null> => {
  try {
    const response = await sendEvent(new AbortController(), {
      type: 'api_key_create',
      params: {
        name,
        source_reference: 'everyarrow:docker-cloud',
      },
    });

    assertCreateSucceeded(response);

    const key = extractCreatedKey(response);
    if (!key) {
      throw new Error('The backend did not return the one-time API key');
    }

    toast.success('Docker Cloud key created successfully');
    return key;
  } catch (error: unknown) {
    toast.error(`Failed to create API key: ${getErrorMessage(error)}`);
    return null;
  }
};
