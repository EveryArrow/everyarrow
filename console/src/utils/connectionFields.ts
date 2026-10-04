import { SupportedServerProperty } from '../models/everyarrow/SupportedServer';

const VISIBLE_CONNECTION_FIELDS = new Set(['host', 'user', 'username']);

export function isSecretConnectionField(property: SupportedServerProperty) {
  return (
    property.is_protected &&
    !VISIBLE_CONNECTION_FIELDS.has(property.property_key.toLowerCase())
  );
}
