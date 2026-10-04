import type { Resource } from '../models/everyarrow/Resource';
import type { DittoeResourceDiscovery } from '../dittoe/discoveryContract';
import { validateDittoeResourceMappings, type DittoeResourceMapping } from '../dittoe/targetMapping';

export default function DittoeReviewFeedback({ mappings, sources, discovery, loading, error }: {
  mappings: DittoeResourceMapping[];
  sources: Resource[];
  discovery: DittoeResourceDiscovery | undefined;
  loading: boolean;
  error: Error | undefined;
}) {
  const validation = validateDittoeResourceMappings(mappings, sources, discovery, { allowUnloadedFields: true });
  const message = loading ? 'Loading target resources…' : error
    ? `Target discovery failed: ${error.message}` : validation.message;
  if (!message) return null;
  const entryId = !loading && !error ? validation.clientEntryId : undefined;
  return (
    <div role="status" className="px-6 py-2 border-t border-amber-200 bg-amber-50 text-sm text-amber-900">
      {message}{' '}
      {entryId && <button type="button" className="underline font-semibold" onClick={() => {
        const row = document.getElementById(`dittoe-mapping-${entryId}`);
        row?.querySelectorAll('details').forEach((details) => { details.open = true; });
        row?.scrollIntoView({ block: 'start', behavior: 'smooth' });
        row?.focus({ preventScroll: true });
      }}>Show affected table</button>}
    </div>
  );
}
