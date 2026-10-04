import { describe, expect, it } from 'vitest';
import { isCreditLimitError } from '../models/ExecutionCredits';
import { mapBackendRequestError } from './backendRequestErrors';

describe('backendRequestErrors', () => {
  it('maps HTTP 402 responses into a typed credit-limit error', () => {
    const error = mapBackendRequestError({
      response: {
        status: 402,
        data: {
          reason: 'CREDITS_EXHAUSTED',
          creditsRequired: 3,
          creditsAvailable: 0,
          correlationId: 'corr-1',
          message: 'Execution credits exhausted',
          upgrade: {
            required: true,
            action: 'upgrade',
          },
        },
      },
    });

    expect(isCreditLimitError(error)).toBe(true);
    if (isCreditLimitError(error)) {
      expect(error.payload.reason).toBe('CREDITS_EXHAUSTED');
      expect(error.payload.creditsRequired).toBe(3);
      expect(error.payload.creditsAvailable).toBe(0);
      expect(error.payload.correlationId).toBe('corr-1');
      expect(error.payload.upgrade?.required).toBe(true);
    }
  });

  it('keeps generic backend errors generic', () => {
    const error = mapBackendRequestError({
      response: {
        status: 500,
        data: {
          message: 'Internal server error',
        },
      },
    });

    expect(isCreditLimitError(error)).toBe(false);
    expect(error.message).toBe('Internal server error');
  });

  it('surfaces an error returned inside an Event Manager response body', () => {
    const error = mapBackendRequestError({
      response: {
        status: 500,
        data: {
          body: {
            success: false,
            message:
              "Connection succeeded, but Foundry generation requires CREATE FUNCTION privileges in schema 'sales'.",
          },
        },
      },
      message: 'Request failed with status code 500',
    });

    expect(error.message).toBe(
      "Connection succeeded, but Foundry generation requires CREATE FUNCTION privileges in schema 'sales'."
    );
  });

  it('surfaces an error from a JSON-encoded response body', () => {
    const error = mapBackendRequestError({
      response: {
        status: 500,
        data: {
          body: JSON.stringify({
            error: 'permission denied for schema production',
          }),
        },
      },
    });

    expect(error.message).toBe('permission denied for schema production');
  });
});
