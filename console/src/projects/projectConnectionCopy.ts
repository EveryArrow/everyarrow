import type CustomerServer from '../models/everyarrow/CustomerServer';
import type { SupportedServer } from '../models/everyarrow/SupportedServer';
import type { CopyReplacementField } from './projectConnectionTypes';

const IMPLICIT_PROTECTED_KEYS = new Set([
  'host',
  'user',
  'username',
  'password',
]);

export const selectCopyReplacementFields = (
  source: CustomerServer,
  supportedServer: SupportedServer
): CopyReplacementField[] => {
  const sourceKeys = new Set(Object.keys(source.connection_details || {}));
  const fields = new Map<string, CopyReplacementField>();

  [...supportedServer.properties]
    .sort((left, right) => (left.order_id ?? 0) - (right.order_id ?? 0))
    .filter((property) => {
      const key = property.property_key.toLowerCase();
      return (
        (property.is_protected || IMPLICIT_PROTECTED_KEYS.has(key)) &&
        (property.is_required || sourceKeys.has(property.property_key))
      );
    })
    .forEach((property) =>
      fields.set(property.property_key, {
        key: property.property_key,
        label: property.display_name || property.property_key,
      })
    );

  sourceKeys.forEach((sourceKey) => {
    if (
      IMPLICIT_PROTECTED_KEYS.has(sourceKey.toLowerCase()) &&
      !fields.has(sourceKey)
    ) {
      fields.set(sourceKey, { key: sourceKey, label: sourceKey });
    }
  });

  return [...fields.values()];
};

export const buildCopyReplacementPayload = (
  fields: CopyReplacementField[],
  values: Record<string, string>
): Record<string, string> => {
  const payload: Record<string, string> = {};
  fields.forEach((field) => {
    const value = values[field.key]?.trim();
    if (!value) {
      throw new Error(`Replacement required for ${field.label}.`);
    }
    payload[field.key] = value;
  });
  return payload;
};
