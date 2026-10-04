import type { SoftDeleteColumns } from './softDeleteConfiguration';

export function SoftDeleteColumnSelectors({ options, value, onChange }: {
  options: { flags: { name: string }[]; dates: { name: string }[] };
  value: SoftDeleteColumns;
  onChange: (columns: SoftDeleteColumns) => void;
}) {
  return <div className="flex flex-wrap gap-4 px-6 py-3">
    <label>Deletion boolean column
      <select aria-label="Deletion boolean column" value={value.deleted_column}
        onChange={event => onChange({ ...value, deleted_column: event.target.value })}>
        <option value="">Choose NOT NULL boolean</option>
        {options.flags.map(field => <option key={field.name} value={field.name}>{field.name}</option>)}
      </select>
    </label>
    <label>Deletion date column
      <select aria-label="Deletion date column" value={value.deleted_at_column}
        onChange={event => onChange({ ...value, deleted_at_column: event.target.value })}>
        <option value="">Choose nullable date or timestamp</option>
        {options.dates.map(field => <option key={field.name} value={field.name}>{field.name}</option>)}
      </select>
    </label>
  </div>;
}
