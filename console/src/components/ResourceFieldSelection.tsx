import type { DittoeFieldSelectionMode } from '../dittoe/wizardDraft';
import { isDittoeWizardResource } from '../dittoe/wizardDraft';
import type { Field } from '../models/everyarrow/Field';
import type { Resource } from '../models/everyarrow/Resource';
import type { EveryArrowGridColumn } from './EveryArrowGrid';
import { EADataWindow } from './EADataWindow';

interface ResourceFieldSelectionProps {
  resource: Resource;
  fields: Field[];
  selectedResource: Resource | undefined;
  onSelectionChange: (fields: Field[], mode: DittoeFieldSelectionMode) => void;
}

const FIELD_COLUMNS: EveryArrowGridColumn<Field>[] = [
  { field: 'name', title: 'Field', minWidth: 180 },
  { field: 'dataType', title: 'Data Type', minWidth: 140 },
];

export function ResourceFieldSelection({
  resource,
  fields,
  selectedResource,
  onSelectionChange,
}: ResourceFieldSelectionProps) {
  const isDiscovered = isDittoeWizardResource(resource);
  const selectedMode =
    selectedResource && isDittoeWizardResource(selectedResource)
      ? selectedResource.dittoe.fieldSelection.mode
      : 'EXPLICIT';
  const selectedFields =
    selectedResource &&
    isDittoeWizardResource(selectedResource) &&
    selectedMode === 'ALL'
      ? fields
      : (selectedResource?.fields ?? []);

  return (
    <div className="space-y-3 bg-white p-3 text-gray-900">
      <p className="sr-only" aria-live="polite">
        {selectedMode === 'ALL'
          ? 'All fields selected'
          : `${selectedFields.length} field${selectedFields.length === 1 ? '' : 's'} selected`}
      </p>
      {isDiscovered && (
        <fieldset className="flex flex-wrap gap-4 rounded-md border border-gray-200 bg-white px-3 py-2">
          <legend className="px-1 text-sm font-medium text-gray-800">
            Field selection
          </legend>
          <label className="flex cursor-pointer items-center gap-2 text-sm text-gray-800">
            <input
              type="radio"
              name={`field-selection-${resource.dittoe.key}`}
              value="ALL"
              checked={Boolean(selectedResource) && selectedMode === 'ALL'}
              className="accent-[#FF9935]"
              onChange={() => onSelectionChange(fields, 'ALL')}
            />
            All fields
          </label>
          <label className="flex cursor-pointer items-center gap-2 text-sm text-gray-800">
            <input
              type="radio"
              name={`field-selection-${resource.dittoe.key}`}
              value="EXPLICIT"
              checked={Boolean(selectedResource) && selectedMode === 'EXPLICIT'}
              className="accent-[#FF9935]"
              onChange={() => onSelectionChange(selectedFields, 'EXPLICIT')}
            />
            Choose fields
          </label>
        </fieldset>
      )}
      <EADataWindow
        fillViewport={false}
        ariaLabel={`${resource.resourceName} fields`}
        data={fields}
        columns={FIELD_COLUMNS}
        getRowId={(field) => field.name}
        selection="multiple"
        showSelectionColumn
        selectedRowIds={selectedFields.map((field) => field.name)}
        pagination={{ pageSize: 100, pageSizes: [25, 50, 100] }}
        responsive="scroll"
        onSelectionChange={(nextFields) =>
          onSelectionChange(nextFields, 'EXPLICIT')
        }
      />
    </div>
  );
}
