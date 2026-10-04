import { describe, expect, it } from 'vitest';
import {
  assertDittoeDiscoveryContext,
  assertDittoeFieldsContext,
  dittoeDiscoveryCacheKey,
  dittoeFieldsCacheKey,
  DittoeContractError,
  parseDittoeResourceDiscovery,
  qualifiedResourceKey,
  type DittoeResourceDiscovery,
} from './discoveryContract';
import {
  dittoeCatalogState,
  dittoeResourceColumns,
} from './resourcePresentation';

const discovery = (
  fadsType: DittoeResourceDiscovery['connection']['fads_type'],
  resourceLabel: string,
  propertyKey: string,
  propertyLabel: string
) => ({
  contract_version: 1,
  connection: {
    customer_server_id: 91,
    supported_server_id: 19,
    name: `${fadsType} connection`,
    fads_type: fadsType,
  },
  role: 'SOURCE',
  capabilities: {
    resource_catalog: true,
    resource_fields: true,
    resource_presentation: true,
    orchestration_metadata: false,
    resource_dependencies: false,
    merge_properties: false,
    new_target_definition: false,
  },
  presentation: {
    resource_name_label: resourceLabel,
    resource_properties: [
      {
        key: propertyKey,
        display_name: propertyLabel,
        used_for_matching: true,
      },
    ],
    identity_property_keys: [propertyKey],
  },
  strategy: { default_id: 7, options: [{ id: 7, name: 'Safe strategy' }] },
  target_definition: null,
  resources: [],
});

describe('DITTOE discovery contract', () => {
  it('preserves connector field character rules', () => {
    const fieldRules = { allowed_character_pattern: String.raw`[^\x00]` };
    const parsed = parseDittoeResourceDiscovery({ ...discovery('API', 'Table', 'dataset', 'Dataset'), role: 'TARGET',
      target_definition: { resource_name_label: 'Table', required_properties: [], field_name_rules: fieldRules },
    });
    expect(parsed.target_definition?.field_name_rules).toEqual(fieldRules);
  });
  it('preserves connector-declared prerequisite creation settings', () => {
    const creation = { policy_property: 'createNamespace', resource_property: 'namespace',
      required_properties: [{ key: 'region', display_name: 'Region', input_type: 'TEXT', required: true }] };
    const parsed = parseDittoeResourceDiscovery({ ...discovery('API', 'Table', 'namespace', 'Namespace'), role: 'TARGET',
      target_definition: { resource_name_label: 'Table', required_properties: [
        { key: 'namespace', display_name: 'Namespace', input_type: 'SELECT', required: true, options: [] },
      ], creation },
    });
    expect(parsed.target_definition?.creation).toEqual(creation);
  });
  it('preserves dataset options independently of table resources', () => {
    const response = discovery('Database', 'Table', 'dataset', 'Dataset');
    const parsed = parseDittoeResourceDiscovery({ ...response, role: 'TARGET',
      target_definition: { resource_name_label: 'Table', required_properties: [
        { key: 'dataset', display_name: 'Dataset', input_type: 'SELECT', required: true, options: ['empty_dataset'] },
      ] },
    });
    expect(parsed.resources).toEqual([]);
    expect(parsed.target_definition?.required_properties[0].options).toEqual(['empty_dataset']);
  });

  it('rejects SELECT descriptors without choices rather than permitting text entry', () => {
    expect(() => parseDittoeResourceDiscovery({ ...discovery('Database', 'Table', 'dataset', 'Dataset'),
      target_definition: { resource_name_label: 'Table', required_properties: [
        { key: 'dataset', display_name: 'Dataset', input_type: 'SELECT', required: true },
      ] },
    })).toThrow('invalid version-1 response');
  });

  it.each(['SOURCE', 'TARGET'] as const)(
    'accepts omitted target descriptors for %s when the capability is false',
    (role) => {
      const response: Record<string, unknown> = {
        ...discovery('Database', 'Table', 'schema', 'Schema'),
        role,
      };
      delete response.target_definition;
      const parsed = parseDittoeResourceDiscovery(response);
      expect(parsed.target_definition).toBeNull();
      expect(assertDittoeDiscoveryContext(parsed, 91, role)).toBe(parsed);
    }
  );

  it.each([undefined, null])(
    'rejects missing target descriptors when the capability is true (%s)',
    (targetDefinition) => {
      const response = discovery('Database', 'Table', 'schema', 'Schema');
      const parsed = parseDittoeResourceDiscovery({
        ...response,
        role: 'TARGET',
        capabilities: { ...response.capabilities, new_target_definition: true },
        target_definition: targetDefinition,
      });
      expect(() => assertDittoeDiscoveryContext(parsed, 91, 'TARGET'))
        .toThrowError(expect.objectContaining({ code: 'DISCOVERY_CONTEXT_MISMATCH' }));
    }
  );

  it.each([
    ['Database', 'Table', 'schema', 'Schema'],
    ['File', 'Object', 'bucket', 'Bucket'],
    ['API', 'Operation', 'path', 'Path'],
    ['Stream', 'Topic', 'namespace', 'Namespace'],
  ] as const)(
    'uses %s connector descriptors without a frontend connector catalog',
    (family, resourceLabel, propertyKey, propertyLabel) => {
      const parsed = parseDittoeResourceDiscovery(
        discovery(family, resourceLabel, propertyKey, propertyLabel)
      );
      expect(dittoeResourceColumns(parsed.presentation)).toEqual([
        { key: 'resource_name', title: resourceLabel },
        { key: propertyKey, title: propertyLabel },
      ]);
    }
  );

  it('keeps same-name resources in different exact-case locations independent', () => {
    const upper = {
      customer_server_id: 91,
      resource_name: 'Orders',
      identity_properties: { schema: 'Sales' },
    };
    const lower = {
      customer_server_id: 91,
      resource_name: 'Orders',
      identity_properties: { schema: 'sales' },
    };
    expect(qualifiedResourceKey(upper)).not.toBe(qualifiedResourceKey(lower));
    expect(() =>
      assertDittoeFieldsContext(
        {
          contract_version: 1,
          resource_reference: lower,
          fields: [],
        },
        upper
      )
    ).toThrowError(
      expect.objectContaining({ code: 'DISCOVERY_CONTEXT_MISMATCH' })
    );
  });

  it('keys caches by authorized connection identity, role, and qualified resource', () => {
    const reference = {
      customer_server_id: 91,
      resource_name: 'Orders',
      identity_properties: { schema: 'Sales' },
    };
    expect(dittoeDiscoveryCacheKey('project', 91, 'SOURCE')).not.toEqual(
      dittoeDiscoveryCacheKey('project', 91, 'TARGET')
    );
    expect(dittoeFieldsCacheKey('project', 'SOURCE', reference)).toContain(
      qualifiedResourceKey(reference)
    );
  });

  it('rejects a response for a different authorized connection or role', () => {
    const parsed = parseDittoeResourceDiscovery(
      discovery('Database', 'Table', 'schema', 'Schema')
    );
    expect(() =>
      assertDittoeDiscoveryContext(parsed, 92, 'SOURCE')
    ).toThrowError(
      expect.objectContaining({ code: 'DISCOVERY_CONTEXT_MISMATCH' })
    );
    expect(() =>
      assertDittoeDiscoveryContext(parsed, 91, 'TARGET')
    ).toThrowError(
      expect.objectContaining({ code: 'DISCOVERY_CONTEXT_MISMATCH' })
    );
  });

  it('distinguishes a backend unsupported response from malformed transport', () => {
    expect(() =>
      parseDittoeResourceDiscovery({
        success: false,
        error_code: 'UNSUPPORTED_CAPABILITY',
        message: 'Resource discovery is not supported.',
      })
    ).toThrowError(expect.objectContaining({ code: 'UNSUPPORTED_CAPABILITY' }));

    try {
      parseDittoeResourceDiscovery({ contract_version: 1, resources: [] });
      throw new Error('Expected malformed response to be rejected.');
    } catch (error) {
      expect(error).toBeInstanceOf(DittoeContractError);
      expect((error as DittoeContractError).code).toBe(
        'DISCOVERY_CONTRACT_INVALID'
      );
    }
  });

  it('preserves a supported empty catalog as a valid response', () => {
    const parsed = parseDittoeResourceDiscovery(
      discovery('Database', 'Table', 'schema', 'Schema')
    );
    expect(parsed.capabilities.resource_catalog).toBe(true);
    expect(parsed.resources).toEqual([]);
    expect(dittoeCatalogState(parsed)).toBe('EMPTY');

    expect(
      dittoeCatalogState({
        ...parsed,
        capabilities: { ...parsed.capabilities, resource_catalog: false },
      })
    ).toBe('UNSUPPORTED');
  });
});
