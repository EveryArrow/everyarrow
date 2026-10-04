// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { sendEvent, sendQuery } from '../hooks/useBackend';
import type { DittoeWizardDraft } from './wizardDraft';
import {
  dittoeWizardPreparationReducer,
  initialDittoeWizardPreparationState,
  previewDittoeWizardDraft,
  submitDittoeWizardDraft,
  DittoeWizardDraftError,
  previewDittoeWizardDraftWithProgress,
  readPendingWizardSave,
} from './wizardDraftService';

vi.mock('../hooks/useBackend', () => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));

const draft: DittoeWizardDraft = {
  contract_version: 1,
  project_id: '20000000-0000-0000-0000-000000000002',
  name: 'Orders orchestration',
  description: '',
  source_customer_server_id: 91,
  target_customer_server_id: 92,
  perch_environment: 'Development',
  pipelines: [
    {
      client_entry_id: '40000000-0000-0000-0000-000000000004',
      pipeline_name: 'Orders pipeline',
      source: {
        resource_reference: {
          customer_server_id: 91,
          resource_name: 'Orders',
          identity_properties: { schema: 'Sales' },
        },
        field_selection: { mode: 'EXPLICIT', field_names: ['OrderID'] },
        strategy_id: 7,
      },
      target: {
        mode: 'DEFINE',
        definition: {
          resource_name: 'OrdersArchive',
          resource_properties: { schema: 'Reporting' },
        },
        strategy_id: 8,
      },
      field_mappings: [
        { source_field_name: 'OrderID', target_field_name: 'OrderKey' },
      ],
    },
  ],
};

const preview = {
  contract_version: 1 as const,
  name: draft.name,
  pipelines: [
    {
      client_entry_id: draft.pipelines[0].client_entry_id,
      pipeline_name: draft.pipelines[0].pipeline_name,
      source: {
        resource_reference: draft.pipelines[0].source.resource_reference,
        selected_field_names: ['OrderID'],
      },
      target: draft.pipelines[0].target,
      field_mappings: draft.pipelines[0].field_mappings,
    },
  ],
  dependencies: { 'Orders pipeline': [] },
  execution_order: ['Orders pipeline'],
  warnings: [],
  preparation_fingerprint: 'fingerprint',
};

describe('DITTOE wizard draft transport', () => {
  beforeEach(() => { vi.clearAllMocks(); sessionStorage.clear(); });

  it('retains save identity after a lost response and never automatically submits twice', async () => {
    vi.mocked(sendEvent).mockRejectedValue(new Error('Response lost'));
    const request = await submitDittoeWizardDraft(draft, false);
    expect(readPendingWizardSave(draft.project_id)).toBe(request);
    expect(sendEvent).toHaveBeenCalledTimes(1);
    expect(vi.mocked(sendEvent).mock.calls[0][1].params.save_request_id).toBe(request);
    expect(await submitDittoeWizardDraft(draft, false)).toBe(request);
    expect(sendEvent).toHaveBeenCalledTimes(1);
  });

  it('reads measured review completion without creating or starting pipelines', async () => {
    const progress = vi.fn();
    let request = '';
    vi.mocked(sendQuery).mockImplementation(async (_ignored, query) => {
      if (query.type === 'preview_dittoe_wizard_draft') {
        request = query.params.operation_request_id;
        return { requestId: request };
      }
      return { requestId: request, completed: true, success: true, preview };
    });
    expect(await previewDittoeWizardDraftWithProgress(draft, progress)).toEqual(preview);
    expect(progress).toHaveBeenLastCalledWith({ completed: 2, total: 2 });
    expect(sendEvent).not.toHaveBeenCalled();
  });

  it('previews and submits the identical versioned draft object', async () => {
    vi.mocked(sendQuery).mockResolvedValue(preview);
    vi.mocked(sendEvent).mockResolvedValue({ requestId: 'request-1' });

    await previewDittoeWizardDraft(draft);
    await submitDittoeWizardDraft(draft, false);

    expect(vi.mocked(sendQuery).mock.calls[0][1]).toEqual({
      type: 'preview_dittoe_wizard_draft',
      params: draft,
    });
    expect(vi.mocked(sendQuery).mock.calls[0][1].params).toBe(draft);
    const submit = vi.mocked(sendEvent).mock.calls[0][1];
    expect(submit.type).toBe('create_pipeline_metadata_group');
    expect(submit.params.wizard_draft).toBe(draft);
    expect(submit.params).not.toHaveProperty('pipeline_metadata_list');
  });

  it('keeps the previewed draft actionable after setup failure', () => {
    const reviewed = dittoeWizardPreparationReducer(
      initialDittoeWizardPreparationState,
      { type: 'PREVIEWED', draft, preview }
    );
    const setup = dittoeWizardPreparationReducer(reviewed, {
      type: 'SETUP_STARTED',
      requestId: 'request-1',
    });
    const failed = dittoeWizardPreparationReducer(setup, {
      type: 'SETUP_FAILED',
      message: 'Target creation failed safely',
    });

    expect(failed).toMatchObject({
      phase: 'REVIEW',
      setupError: 'Target creation failed safely',
    });
    expect(failed.phase === 'REVIEW' && failed.draft).toBe(draft);
    expect(failed.phase === 'REVIEW' && failed.preview).toBe(preview);
  });

  it('saves from editing without a second review and returns validation failures to editing', () => {
    const saving = dittoeWizardPreparationReducer(initialDittoeWizardPreparationState,
      { type: 'SAVE_STARTED', draft, requestId: 'save-1' });
    expect(saving.phase).toBe('SETUP');
    expect(dittoeWizardPreparationReducer(saving, { type: 'SETUP_FAILED', message: 'Invalid target' }))
      .toEqual({ phase: 'EDITING', previewError: 'Invalid target' });
  });

  it.each([
    {
      response: {
        success: false,
        error_code: 'TARGET_PROPERTY_REQUIRED',
        message: 'Dataset is required.',
      },
      code: 'TARGET_PROPERTY_REQUIRED',
      message: 'Dataset is required.',
    },
    {
      response: {
        body: {
          success: false,
          error_code: 'FIELD_NOT_FOUND',
          message: 'Field was not found.',
        },
      },
      code: 'FIELD_NOT_FOUND',
      message: 'Field was not found.',
    },
    {
      response: {
        data: JSON.stringify({
          success: false,
          error_code: 'DISCOVERY_FAILED',
          message: 'Target discovery failed.',
        }),
      },
      code: 'DISCOVERY_FAILED',
      message: 'Target discovery failed.',
    },
  ])(
    'preserves canonical preview failure envelopes through wrappers',
    async ({ response, code, message }) => {
      vi.mocked(sendQuery).mockResolvedValue(response);

      const error = await previewDittoeWizardDraft(draft).catch(
        (failure: unknown) => failure
      );

      expect(error).toBeInstanceOf(DittoeWizardDraftError);
      expect(error).toMatchObject({
        code,
        message,
      });
      if (!(error instanceof DittoeWizardDraftError)) throw new Error('Expected a draft error');
      expect(error.message).not.toContain('invalid version-1 response');
    }
  );

  it('retains a preview failure as actionable editing state', () => {
    const failed = dittoeWizardPreparationReducer(
      initialDittoeWizardPreparationState,
      { type: 'PREVIEW_FAILED', message: 'Dataset is required.' }
    );

    expect(failed).toEqual({
      phase: 'EDITING',
      previewError: 'Dataset is required.',
    });
  });
});
