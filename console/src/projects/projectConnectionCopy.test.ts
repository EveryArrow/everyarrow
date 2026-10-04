import { describe, expect, it } from 'vitest';
import type CustomerServer from '../models/everyarrow/CustomerServer';
import type { SupportedServer } from '../models/everyarrow/SupportedServer';
import {
  buildCopyReplacementPayload,
  selectCopyReplacementFields,
} from './projectConnectionCopy';

const source = {
  id: 7,
  name: 'Warehouse',
  type: 'Database',
  server_type: 'PostgreSQL',
  supported_server_id: 3,
  connection_details: {
    host: 'db.internal',
    password: 'source-password',
    database: 'warehouse',
  },
  additional_properties: {},
  created_at: new Date('2026-08-04T00:00:00Z'),
  updated_at: null,
} satisfies CustomerServer;

const supportedServer = {
  id: 3,
  name: 'PostgreSQL',
  properties: [
    {
      property_key: 'host',
      display_name: 'Host',
      is_protected: false,
      is_required: true,
      order_id: 1,
    },
    {
      property_key: 'password',
      display_name: 'Password',
      is_protected: true,
      is_required: true,
      order_id: 2,
    },
    {
      property_key: 'database',
      display_name: 'Database',
      is_protected: false,
      is_required: true,
      order_id: 3,
    },
  ],
} as SupportedServer;

describe('safe project connection copy', () => {
  it('requests replacements for protected fields without reading their values', () => {
    expect(selectCopyReplacementFields(source, supportedServer)).toEqual([
      { key: 'host', label: 'Host' },
      { key: 'password', label: 'Password' },
    ]);
  });

  it('rejects an incomplete replacement payload', () => {
    expect(() =>
      buildCopyReplacementPayload(
        [
          { key: 'host', label: 'Host' },
          { key: 'password', label: 'Password' },
        ],
        { host: 'new-host' }
      )
    ).toThrow('Replacement required for Password.');
  });
});
