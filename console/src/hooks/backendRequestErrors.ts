import {
  CreditLimitError,
  normalizeCreditDenialPayload,
} from '../models/ExecutionCredits';

interface BackendErrorShape {
  response?: {
    status?: number;
    data?: unknown;
  };
  message?: string;
}

export const mapBackendRequestError = (error: unknown): Error => {
  const backendError = error as BackendErrorShape;
  const status = backendError.response?.status;

  if (status === 402) {
    return new CreditLimitError(
      normalizeCreditDenialPayload(backendError.response?.data)
    );
  }

  return new Error(errorMessage(backendError, error));
};

const errorMessage = (
  backendError: BackendErrorShape,
  originalError: unknown
): string => {
  const responseMessage = nestedErrorMessage(backendError.response?.data);
  if (responseMessage) {
    return responseMessage;
  }

  if (backendError.message) {
    return backendError.message;
  }

  return String(originalError);
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const nestedErrorMessage = (
  value: unknown,
  depth = 0
): string | undefined => {
  if (depth > 5) {
    return undefined;
  }

  if (typeof value === 'string') {
    const message = stringValue(value);
    if (!message) {
      return undefined;
    }

    try {
      return nestedErrorMessage(JSON.parse(message), depth + 1) || message;
    } catch {
      return message;
    }
  }

  if (!isRecord(value)) {
    return undefined;
  }

  for (const key of ['body', 'data', 'response', 'cause']) {
    const message = nestedErrorMessage(value[key], depth + 1);
    if (message) {
      return message;
    }
  }

  for (const key of ['message', 'error', 'detail', 'reason']) {
    const message = stringValue(value[key]);
    if (message) {
      return message;
    }
  }

  return undefined;
};

const stringValue = (value: unknown): string | undefined => {
  if (typeof value !== 'string') {
    return undefined;
  }

  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
};
