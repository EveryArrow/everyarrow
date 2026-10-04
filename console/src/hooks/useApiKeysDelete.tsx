import { sendEvent } from './useBackend';
import { toast } from 'sonner';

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

function assertDeleteSucceeded(response: unknown): void {
  if (!isBackendResponse(response)) {
    return;
  }

  if (response.body?.success === false) {
    throw new Error(response.body.message || 'Failed to delete API key');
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

export const deleteApiKey = async (id: string): Promise<boolean> => {
  try {
    const response = await sendEvent(new AbortController(), {
      type: 'api_key_delete',
      params: {
        id,
      },
    });

    assertDeleteSucceeded(response);

    toast.success('API Key deleted successfully');
    return true;
  } catch (error: unknown) {
    toast.error(`Failed to delete API key: ${getErrorMessage(error)}`);
    return false;
  }
};
