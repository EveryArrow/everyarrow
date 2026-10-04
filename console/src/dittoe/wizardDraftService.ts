import { z } from 'zod';
import { sendEvent, sendQuery } from '../hooks/useBackend';
import { unwrapResponse } from '../utils/unwrapResponse';
import type { DittoeWizardDraft } from './wizardDraft';

const resourceReference = z
  .object({
    customer_server_id: z.number().int().positive(),
    resource_name: z.string().min(1),
    identity_properties: z.record(z.string()),
  })
  .strict();

const previewSchema = z
  .object({
    contract_version: z.literal(1),
    name: z.string().min(1),
    pipelines: z.array(
      z
        .object({
          client_entry_id: z.string().uuid(),
          pipeline_name: z.string().min(1),
          source: z
            .object({
              resource_reference: resourceReference,
              selected_field_names: z.array(z.string().min(1)),
            })
            .strict(),
          target: z.union([
            z
              .object({
                mode: z.literal('EXISTING'),
                resource_reference: resourceReference,
              })
              .passthrough(),
            z
              .object({
                mode: z.literal('DEFINE'),
                definition: z
                  .object({
                    resource_name: z.string().min(1),
                    resource_properties: z.record(z.string()),
                  })
                  .strict(),
              })
              .passthrough(),
          ]),
          field_mappings: z.array(
            z
              .object({
                source_field_name: z.string().min(1),
                target_field_name: z.string().min(1),
                source_data_type: z.string().min(1).optional(),
                target_data_type: z.string().min(1).optional(),
              })
              .strict()
          ),
        })
        .passthrough()
    ),
    dependencies: z.record(z.array(z.string())),
    execution_order: z.array(z.string()),
    warnings: z.array(z.string()),
    preparation_fingerprint: z.string().min(1),
  })
  .passthrough();

export type DittoeWizardDraftPreview = z.infer<typeof previewSchema>;

export interface WizardMeasuredProgress { completed: number; total: number }

export const previewDittoeWizardDraftWithProgress = async (
  draft: DittoeWizardDraft,
  onProgress: (progress: WizardMeasuredProgress) => void,
  signal?: AbortSignal
): Promise<DittoeWizardDraftPreview> => {
  const requestId = crypto.randomUUID();
  onProgress({ completed: 0, total: draft.pipelines.length + 1 });
  const started = unwrapResponse(await sendQuery(null, {
    type: 'preview_dittoe_wizard_draft',
    params: { operation_request_id: requestId, wizard_draft: draft },
  }));
  const failure = findFailureEnvelope(started);
  if (failure) throw failure;
  if (!started || typeof started !== 'object' || !('requestId' in started) || started.requestId !== requestId) {
    throw new Error('Review did not return its operation identity.');
  }
  const deadline = Date.now() + 15 * 60 * 1000;
  while (Date.now() < deadline) {
    signal?.throwIfAborted();
    const status = z.object({
      requestId: z.string(), completed: z.boolean(), success: z.boolean().optional(),
      currentStep: z.number().nonnegative().optional(), totalSteps: z.number().positive().optional(),
      message: z.string().optional(), preview: z.unknown().optional(), interrupted: z.boolean().optional(),
    }).parse(unwrapResponse(await sendQuery(null, {
      type: 'get_dittoe_setup_status', params: { request_id: requestId },
    })));
    signal?.throwIfAborted();
    if (status.requestId !== requestId) throw new Error('Review status identity mismatch.');
    if (status.completed) {
      if (!status.success) throw new Error(status.message || 'Review failed.');
      const preview = previewSchema.parse(status.preview);
      onProgress({ completed: draft.pipelines.length + 1, total: draft.pipelines.length + 1 });
      return preview;
    }
    if (status.interrupted) throw new Error(status.message || 'Review interrupted.');
    onProgress({ completed: status.currentStep ?? 0, total: status.totalSteps ?? draft.pipelines.length + 1 });
    await new Promise(resolve => setTimeout(resolve, 2000));
  }
  throw new Error('Review has not completed. No orchestration was saved or started.');
};

const pendingKey = (projectId: string, pipeline: boolean) => `dittoe.pending-save.${projectId}.${pipeline ? 'pipeline' : 'orchestration'}`;
export const readPendingWizardSave = (projectId?: string, pipeline = false): string | null =>
  projectId ? sessionStorage.getItem(pendingKey(projectId, pipeline)) : null;
export const clearPendingWizardSave = (projectId: string, pipeline = false) => sessionStorage.removeItem(pendingKey(projectId, pipeline));

export class DittoeWizardDraftError extends Error {
  constructor(
    public readonly code: string,
    message: string
  ) {
    super(message);
    this.name = 'DittoeWizardDraftError';
  }
}

const parseJsonString = (value: unknown): unknown => {
  if (typeof value !== 'string') return value;
  try {
    return JSON.parse(value);
  } catch {
    return value;
  }
};

const findFailureEnvelope = (value: unknown): DittoeWizardDraftError | null => {
  const parsed = parseJsonString(value);
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return null;
  }
  const record = parsed as Record<string, unknown>;
  if (record.success === false || record.status === 'error') {
    return new DittoeWizardDraftError(
      typeof record.error_code === 'string'
        ? record.error_code
        : 'DRAFT_PREVIEW_FAILED',
      typeof record.message === 'string' && record.message.trim()
        ? record.message
        : 'DITTOE draft preview failed.'
    );
  }
  for (const key of ['body', 'data'] as const) {
    const nested = findFailureEnvelope(record[key]);
    if (nested) return nested;
  }
  return null;
};

export const previewDittoeWizardDraft = async (
  draft: DittoeWizardDraft
): Promise<DittoeWizardDraftPreview> => {
  const response = await sendQuery(null, {
    type: 'preview_dittoe_wizard_draft',
    params: draft,
  });
  const responseFailure = findFailureEnvelope(response);
  if (responseFailure) throw responseFailure;
  const unwrapped = unwrapResponse(response);
  const unwrappedFailure = findFailureEnvelope(unwrapped);
  if (unwrappedFailure) throw unwrappedFailure;
  const parsed = previewSchema.safeParse(unwrapped);
  if (!parsed.success) {
    throw new Error('Draft preview returned an invalid version-1 response.');
  }
  return parsed.data;
};

export const submitDittoeWizardDraft = async (
  draft: DittoeWizardDraft,
  isCreatedBySystem: boolean
): Promise<string> => {
  const pending = readPendingWizardSave(draft.project_id, isCreatedBySystem);
  if (pending) return pending;
  const requestId = crypto.randomUUID();
  // Store only identity, never draft data or credentials. A lost response must not cause another save.
  sessionStorage.setItem(pendingKey(draft.project_id, isCreatedBySystem), requestId);
  try {
  const response = await sendEvent(
    null,
    {
      type: 'create_pipeline_metadata_group',
      params: {
        wizard_draft: draft,
        is_created_by_system: isCreatedBySystem,
        save_request_id: requestId,
      },
    },
    5 * 60 * 1000
  );
  if (response?.requestId !== requestId) {
    throw new Error('Draft setup did not return a request ID.');
  }
  return response.requestId;
  } catch {
    // Observe the original request; never retry creation after an ambiguous transport failure.
    return requestId;
  }
};

export type DittoeWizardPreparationState =
  | { phase: 'EDITING'; previewError?: string }
  | {
      phase: 'REVIEW';
      draft: DittoeWizardDraft;
      preview: DittoeWizardDraftPreview;
      setupError?: string;
    }
  | {
      phase: 'SETUP';
      draft: DittoeWizardDraft;
      preview?: DittoeWizardDraftPreview;
      requestId: string;
    };

export type DittoeWizardPreparationAction =
  | { type: 'EDIT' }
  | { type: 'PREVIEW_FAILED'; message: string }
  | {
      type: 'PREVIEWED';
      draft: DittoeWizardDraft;
      preview: DittoeWizardDraftPreview;
    }
  | { type: 'SETUP_STARTED'; requestId: string }
  | { type: 'SAVE_STARTED'; requestId: string; draft: DittoeWizardDraft }
  | { type: 'SETUP_FAILED'; message: string };

export const initialDittoeWizardPreparationState: DittoeWizardPreparationState =
  { phase: 'EDITING' };

export const dittoeWizardPreparationReducer = (
  state: DittoeWizardPreparationState,
  action: DittoeWizardPreparationAction
): DittoeWizardPreparationState => {
  switch (action.type) {
    case 'SAVE_STARTED':
      return { phase: 'SETUP', requestId: action.requestId, draft: action.draft };
    case 'EDIT':
      return initialDittoeWizardPreparationState;
    case 'PREVIEW_FAILED':
      return { phase: 'EDITING', previewError: action.message };
    case 'PREVIEWED':
      return {
        phase: 'REVIEW',
        draft: action.draft,
        preview: action.preview,
      };
    case 'SETUP_STARTED':
      if (state.phase !== 'REVIEW') return state;
      return {
        phase: 'SETUP',
        draft: state.draft,
        preview: state.preview,
        requestId: action.requestId,
      };
    case 'SETUP_FAILED':
      if (state.phase !== 'SETUP') return state;
      if (!state.preview) return { phase: 'EDITING', previewError: action.message };
      return {
        phase: 'REVIEW',
        draft: state.draft,
        preview: state.preview,
        setupError: action.message,
      };
  }
};
