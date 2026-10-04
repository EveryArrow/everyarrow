import { sendEvent } from '../hooks/useBackend';
import {
  PlatformUserCreateInput,
  PlatformUserCreateParams,
} from '../models/PlatformUser';

interface ServiceErrorResponse {
  success?: boolean;
  status?: string;
  message?: string;
  error?: string;
}

type PlatformUserRequester = (
  abortController: AbortController | null,
  payload: {
    type: 'create_principal';
    params: PlatformUserCreateParams;
  }
) => Promise<unknown>;

const serviceErrorMessage = (response: unknown): string | undefined => {
  if (response == null || typeof response !== 'object') {
    return undefined;
  }

  const result = response as ServiceErrorResponse;
  const failed =
    result.success === false || result.status?.toLowerCase() === 'error';

  if (!failed) {
    return undefined;
  }

  return result.message || result.error || 'Platform User creation failed.';
};

export const assertServiceSucceeded = <T>(response: T): T => {
  const errorMessage = serviceErrorMessage(response);

  if (errorMessage) {
    throw new Error(errorMessage);
  }

  return response;
};

export const createPlatformUser = async (
  input: PlatformUserCreateInput,
  requester: PlatformUserRequester = sendEvent,
  principalIdFactory: () => string = () => crypto.randomUUID()
): Promise<unknown> => {
  const params: PlatformUserCreateParams = {
    ...input,
    principal_id: principalIdFactory(),
  };
  const response = await requester(null, {
    type: 'create_principal',
    params,
  });
  return assertServiceSucceeded(response);
};
