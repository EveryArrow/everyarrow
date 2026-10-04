import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import type { DittoeWizardDraft } from '../dittoe/wizardDraft';
import type { DittoeWizardDraftPreview } from '../dittoe/wizardDraftService';
import DittoeWizardReview from './DittoeWizardReview';

const sourceReference = {
  customer_server_id: 91,
  resource_name: 'Orders',
  identity_properties: { schema: 'Sales' },
};
const existingReference = {
  customer_server_id: 92,
  resource_name: 'Orders',
  identity_properties: { schema: 'Reporting' },
};

describe('DITTOE wizard review', () => {
  it('shows qualified endpoint identities and preview-normalized DEFINE properties', () => {
    const draft = {
      contract_version: 1,
      project_id: '20000000-0000-0000-0000-000000000002',
      name: 'Review identities',
      description: '',
      source_customer_server_id: 91,
      target_customer_server_id: 92,
      perch_environment: 'Development',
      pipelines: [],
    } satisfies DittoeWizardDraft;
    const preview = {
      contract_version: 1,
      name: draft.name,
      pipelines: [
        {
          client_entry_id: '40000000-0000-0000-0000-000000000004',
          pipeline_name: 'Existing target',
          source: {
            resource_reference: sourceReference,
            selected_field_names: ['OrderID'],
          },
          target: {
            mode: 'EXISTING',
            resource_reference: existingReference,
          },
          field_mappings: [
            { source_field_name: 'OrderID', target_field_name: 'OrderID' },
          ],
        },
        {
          client_entry_id: '50000000-0000-0000-0000-000000000005',
          pipeline_name: 'Defined target',
          source: {
            resource_reference: sourceReference,
            selected_field_names: ['OrderID'],
          },
          target: {
            mode: 'DEFINE',
            definition: {
              resource_name: 'Exports/Orders.CSV',
              resource_properties: {
                bucket: 'Case-Sensitive-Bucket',
                objectKey: 'normalized/Exports/Orders.CSV',
              },
            },
          },
          field_mappings: [
            { source_field_name: 'OrderID', target_field_name: ' Order Key ', source_data_type: 'XML', target_data_type: 'String' },
          ],
        },
      ],
      dependencies: {},
      execution_order: ['Existing target', 'Defined target'],
      warnings: [],
      preparation_fingerprint: 'fingerprint',
    } satisfies DittoeWizardDraftPreview;

    const markup = renderToStaticMarkup(
      <DittoeWizardReview
        draft={draft}
        preview={preview}
        setupError={undefined}
        onEdit={vi.fn()}
      />
    );

    expect(markup).toContain('Source identity (connection #91)');
    expect(markup).toContain('Sales');
    expect(markup).toContain('Target identity (connection #92)');
    expect(markup).toContain('Reporting');
    expect(markup).toContain('Normalized target definition');
    expect(markup).toContain('Case-Sensitive-Bucket');
    expect(markup).toContain('normalized/Exports/Orders.CSV');
    expect(markup).toContain('XML');
    expect(markup).toContain('String');
  });
});
