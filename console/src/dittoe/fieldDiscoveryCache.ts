import {
  assertDittoeFieldsContext,
  parseDittoeResourceFields,
  type DittoeResourceReference,
} from './discoveryContract';

/** Short-lived presentation metadata; the server validates fields again when saving. */
export function reusableFieldResult(
  value: unknown,
  reference: DittoeResourceReference,
  sessionStartedAt: number,
  now = Date.now()
) {
  if (!value || typeof value !== 'object' || !('discoveredAt' in value))
    return undefined;
  const { discoveredAt: time, ...payload } = value;
  if (
    typeof time !== 'number' ||
    !Number.isFinite(time) ||
    time < sessionStartedAt ||
    time > now ||
    now - time > 120_000
  )
    return undefined;
  try {
    const fields = assertDittoeFieldsContext(
      parseDittoeResourceFields(payload),
      reference
    );
    return fields.fields.length ? fields : undefined;
  } catch {
    return undefined;
  }
}
