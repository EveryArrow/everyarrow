import { describe, expect, it } from 'vitest';
import { buildClientOperationFailurePayload } from './clientOperationFailurePayload';

describe('buildClientOperationFailurePayload', () => {
  it('preserves the project and support correlation fields', () => {
    expect(
      buildClientOperationFailurePayload({
        projectId: 'project-1',
        operation: 'create_orchestration',
        stage: 'prepare_pipeline_metadata',
        correlationId: 'correlation-1',
        message: 'Selected resources were lost before save.',
      })
    ).toEqual({
      type: 'report_client_operation_failure',
      params: {
        project_id: 'project-1',
        operation: 'create_orchestration',
        stage: 'prepare_pipeline_metadata',
        correlation_id: 'correlation-1',
        message: 'Selected resources were lost before save.',
      },
    });
  });
});
