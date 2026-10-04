import { sendEvent } from '../hooks/useBackend';
import {
  buildClientOperationFailurePayload,
  ClientOperationFailure,
} from './clientOperationFailurePayload';

export {
  buildClientOperationFailurePayload,
  createOperationCorrelationId,
} from './clientOperationFailurePayload';
export type { ClientOperationFailure } from './clientOperationFailurePayload';

export const reportClientOperationFailure = async (
  failure: ClientOperationFailure
): Promise<void> => {
  try {
    await sendEvent(null, buildClientOperationFailurePayload(failure));
  } catch (reportingError) {
    console.error('Unable to report client operation failure', reportingError);
  }
};
