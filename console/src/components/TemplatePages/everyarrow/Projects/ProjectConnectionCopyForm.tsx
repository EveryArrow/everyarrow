import { Input } from '../../../input';
import type { CopyReplacementField } from '../../../../projects/projectConnectionTypes';

interface ProjectConnectionCopyFormProps {
  fields: CopyReplacementField[];
  values: Record<string, string>;
  onChange: (key: string, value: string) => void;
}

export default function ProjectConnectionCopyForm({
  fields,
  values,
  onChange,
}: ProjectConnectionCopyFormProps) {
  return (
    <div className="space-y-4">
      <div className="rounded-md border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900">
        Protected values are never copied or displayed. Enter a new value for
        every field below.
      </div>
      {fields.map((field) => (
        <label key={field.key} className="block space-y-1.5 text-sm">
          <span className="font-medium text-slate-800">{field.label}</span>
          <Input
            type="password"
            autoComplete="new-password"
            aria-label={`Replace ${field.label}`}
            value={values[field.key] || ''}
            onChange={(event) => onChange(field.key, event.target.value)}
          />
        </label>
      ))}
    </div>
  );
}
