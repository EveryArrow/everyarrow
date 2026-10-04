export interface ClientOperationFailure {
  projectId?: string;
  operation: string;
  stage: string;
  correlationId: string;
  message: string;
}

export const createOperationCorrelationId = (): string => {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`;
};

export const buildClientOperationFailurePayload = (
  failure: ClientOperationFailure
) => ({
  type: 'report_client_operation_failure',
  params: {
    ...(failure.projectId ? { project_id: failure.projectId } : {}),
    operation: failure.operation,
    stage: failure.stage,
    correlation_id: failure.correlationId,
    message: failure.message,
  },
});
