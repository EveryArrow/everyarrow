import { XCircle } from 'lucide-react';
import { usePerchStore } from '../../store/perchStore';

export default function PerchFailuresOnlyToggle() {
  const failuresOnly = usePerchStore((state) => state.failuresOnly);
  const updateFailuresOnly = usePerchStore((state) => state.updateFailuresOnly);

  return (
    <label className="inline-flex h-10 cursor-pointer items-center gap-2 rounded-md px-2 text-sm font-medium text-white hover:bg-white/10">
      <input
        type="checkbox"
        checked={failuresOnly}
        onChange={(event) => updateFailuresOnly(event.target.checked)}
        className="h-4 w-4 accent-orange-500"
      />
      <XCircle className="h-4 w-4" />
      Failures only
    </label>
  );
}
