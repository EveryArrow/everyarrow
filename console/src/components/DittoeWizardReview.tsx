import type { DittoeWizardDraft } from '../dittoe/wizardDraft';
import type { DittoeWizardDraftPreview } from '../dittoe/wizardDraftService';

const IdentityProperties = ({
  title,
  customerServerId,
  properties,
}: {
  title: string;
  customerServerId?: number;
  properties: Record<string, string>;
}) => (
  <div className="mt-2 text-sm text-gray-700">
    <p className="font-medium">
      {title}
      {customerServerId ? ` (connection #${customerServerId})` : ''}
    </p>
    <dl className="grid grid-cols-[max-content_1fr] gap-x-3">
      {Object.entries(properties).map(([key, value]) => (
        <div className="contents" key={key}>
          <dt>{key}</dt>
          <dd>{value}</dd>
        </div>
      ))}
    </dl>
  </div>
);

const DittoeWizardReview = ({
  draft,
  preview,
  setupError,
  onEdit,
}: {
  draft: DittoeWizardDraft;
  preview: DittoeWizardDraftPreview;
  setupError: string | undefined;
  onEdit: () => void;
}) => (
  <div className="space-y-4 p-4" data-testid="dittoe-wizard-review">
    <div className="flex items-start justify-between gap-4">
      <div>
        <h2 className="text-lg font-semibold text-gray-900">
          Review {preview.name}
        </h2>
        <p className="text-sm text-gray-600">
          Confirm the exact resources, fields, and target definitions before
          setup.
        </p>
        <p className="text-xs text-gray-500">
          Version {draft.contract_version} draft
        </p>
      </div>
      <button
        type="button"
        className="rounded border border-gray-300 px-3 py-2 text-sm text-gray-800"
        onClick={onEdit}
      >
        Edit mappings
      </button>
    </div>
    {setupError && (
      <p
        role="alert"
        className="rounded border border-red-200 bg-red-50 p-3 text-sm text-red-700"
      >
        Setup failed: {setupError}
      </p>
    )}
    {preview.warnings.length > 0 && (
      <ul className="rounded border border-amber-200 bg-amber-50 p-3 text-sm text-amber-800">
        {preview.warnings.map((warning) => (
          <li key={warning}>{warning}</li>
        ))}
      </ul>
    )}
    <div className="space-y-3">
      {preview.pipelines.map((pipeline) => (
        <section
          key={pipeline.client_entry_id}
          className="rounded border border-gray-200 p-3"
        >
          <h3 className="font-semibold text-gray-900">
            {pipeline.pipeline_name}
          </h3>
          <p className="text-sm text-gray-700">
            Source: {pipeline.source.resource_reference.resource_name}
          </p>
          <IdentityProperties
            title="Source identity"
            customerServerId={
              pipeline.source.resource_reference.customer_server_id
            }
            properties={pipeline.source.resource_reference.identity_properties}
          />
          <p className="text-sm text-gray-700">
            Fields: {pipeline.source.selected_field_names.join(', ')}
          </p>
          <p className="text-sm text-gray-700">
            Target:{' '}
            {pipeline.target.mode === 'EXISTING'
              ? pipeline.target.resource_reference.resource_name
              : pipeline.target.definition.resource_name}{' '}
            ({pipeline.target.mode})
          </p>
          {pipeline.target.mode === 'EXISTING' ? (
            <IdentityProperties
              title="Target identity"
              customerServerId={
                pipeline.target.resource_reference.customer_server_id
              }
              properties={
                pipeline.target.resource_reference.identity_properties
              }
            />
          ) : (
            <IdentityProperties
              title="Normalized target definition"
              properties={pipeline.target.definition.resource_properties}
            />
          )}
          <ul className="mt-2 text-sm text-gray-700">
            {pipeline.field_mappings.map(
              ({ source_field_name, target_field_name, source_data_type, target_data_type }) => (
                <li key={source_field_name}>
                  {source_field_name} → {target_field_name}
                  {source_data_type && target_data_type && (
                    <span> ({source_data_type} → {target_data_type})</span>
                  )}
                </li>
              )
            )}
          </ul>
        </section>
      ))}
    </div>
    <p className="text-xs text-gray-500">
      Preparation fingerprint: {preview.preparation_fingerprint}
    </p>
  </div>
);

export default DittoeWizardReview;
