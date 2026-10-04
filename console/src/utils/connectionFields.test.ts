import { describe, expect, it } from 'vitest';

import { SupportedServerProperty } from '../models/everyarrow/SupportedServer';
import { isSecretConnectionField } from './connectionFields';

const property = (property_key: string, is_protected = true) =>
  ({ property_key, is_protected }) as SupportedServerProperty;

describe('isSecretConnectionField', () => {
  it.each(['host', 'user', 'username', 'HOST', 'User']) (
    'keeps the connection identifier %s visible',
    (key) => expect(isSecretConnectionField(property(key))).toBe(false),
  );

  it('continues to mask credentials', () => {
    expect(isSecretConnectionField(property('password'))).toBe(true);
    expect(isSecretConnectionField(property('secret_access_key'))).toBe(true);
  });

  it('keeps ordinary fields visible', () => {
    expect(isSecretConnectionField(property('database', false))).toBe(false);
  });
});
