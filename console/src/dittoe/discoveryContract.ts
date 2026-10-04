import { z } from 'zod';
import { objectNameRulesSchema } from './objectNameRules';
import { unwrapResponse } from '../utils/unwrapResponse';

export const DITTOE_DISCOVERY_CONTRACT_VERSION = 1 as const;
export type DittoeConnectionRole = 'SOURCE' | 'TARGET';

const stringMap = z.record(z.string());
const resourceReferenceSchema = z
  .object({
    customer_server_id: z.number().int().positive(),
    resource_name: z.string().min(1),
    identity_properties: stringMap,
  })
  .strict();

const resourcePropertyDescriptorSchema = z
  .object({
    key: z.string().min(1),
    display_name: z.string().min(1),
    used_for_matching: z.boolean(),
  })
  .strict();

const targetPropertyDescriptorSchema = z
  .object({
    key: z.string().min(1),
    display_name: z.string().min(1),
    input_type: z.enum(['TEXT', 'SELECT']),
    options: z.array(z.string().min(1)).optional(),
    required: z.boolean(),
    name_rules: objectNameRulesSchema.optional(),
  })
  .strict()
  .refine((property) => property.input_type !== 'SELECT' || property.options !== undefined,
    'SELECT properties must include their choices.');

const fieldSchema = z
  .object({
    name: z.string().min(1),
    data_type: z.string().min(1),
    nullable: z.boolean(),
  })
  .strict();

const discoverySchema = z
  .object({
    contract_version: z.literal(DITTOE_DISCOVERY_CONTRACT_VERSION),
    connection: z
      .object({
        customer_server_id: z.number().int().positive(),
        supported_server_id: z.number().int().positive(),
        name: z.string().min(1),
        fads_type: z.enum(['Database', 'File', 'API', 'Stream']),
      })
      .strict(),
    role: z.enum(['SOURCE', 'TARGET']),
    capabilities: z
      .object({
        resource_catalog: z.boolean(),
        resource_fields: z.boolean(),
        resource_presentation: z.boolean(),
        orchestration_metadata: z.boolean(),
        resource_dependencies: z.boolean(),
        merge_properties: z.boolean(),
        new_target_definition: z.boolean(),
      })
      .strict(),
    presentation: z
      .object({
        resource_name_label: z.string().min(1),
        resource_properties: z.array(resourcePropertyDescriptorSchema),
        identity_property_keys: z.array(z.string().min(1)),
      })
      .strict(),
    strategy: z
      .object({
        default_id: z.number().int().positive(),
        options: z.array(
          z
            .object({
              id: z.number().int().positive(),
              name: z.string().min(1),
            })
            .strict()
        ),
      })
      .strict(),
    target_definition: z
      .object({
        resource_name_label: z.string().min(1),
        required_properties: z.array(targetPropertyDescriptorSchema),
        creation: z.object({
          policy_property: z.string().min(1),
          resource_property: z.string().min(1),
          required_properties: z.array(targetPropertyDescriptorSchema),
        }).strict().optional(),
        resource_name_rules: objectNameRulesSchema.optional(),
        field_name_rules: z.object({
          allowed_character_pattern: z.string().min(1),
        }).strict().optional(),
      })
      .strict()
      .nullable()
      .default(null),
    resources: z.array(
      z
        .object({
          reference: resourceReferenceSchema,
          properties: stringMap,
        })
        .strict()
    ),
  })
  .strict();

const fieldsSchema = z
  .object({
    contract_version: z.literal(DITTOE_DISCOVERY_CONTRACT_VERSION),
    resource_reference: resourceReferenceSchema,
    fields: z.array(fieldSchema),
  })
  .strict();

export type DittoeResourceReference = z.infer<typeof resourceReferenceSchema>;
export type DittoeResourceDiscovery = z.infer<typeof discoverySchema>;
export type DittoeDiscoveredResource =
  DittoeResourceDiscovery['resources'][number];
export type DittoeDiscoveredField = z.infer<typeof fieldSchema>;
export type DittoeResourceFields = z.infer<typeof fieldsSchema>;

export class DittoeContractError extends Error {
  constructor(
    public readonly code: string,
    message: string
  ) {
    super(message);
    this.name = 'DittoeContractError';
  }
}

const errorFrom = (value: unknown): DittoeContractError | null => {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
  const record = value as Record<string, unknown>;
  if (record.success !== false && record.status !== 'error') return null;
  const code =
    typeof record.error_code === 'string'
      ? record.error_code
      : 'DISCOVERY_FAILED';
  const message =
    typeof record.message === 'string' && record.message.trim()
      ? record.message
      : 'DITTOE discovery failed.';
  return new DittoeContractError(code, message);
};

const parse = <T extends z.ZodTypeAny>(
  response: unknown,
  schema: T,
  operation: string
): z.output<T> => {
  const directError = errorFrom(response);
  if (directError) throw directError;
  const unwrapped = unwrapResponse(response);
  const responseBody =
    unwrapped === response &&
    response &&
    typeof response === 'object' &&
    !Array.isArray(response)
      ? (response as Record<string, unknown>).body
      : undefined;
  const value = responseBody ?? unwrapped;
  const nestedError = errorFrom(value);
  if (nestedError) throw nestedError;
  const parsed = schema.safeParse(value);
  if (!parsed.success) {
    throw new DittoeContractError(
      'DISCOVERY_CONTRACT_INVALID',
      `${operation} returned an invalid version-1 response.`
    );
  }
  return parsed.data;
};

export const parseDittoeResourceDiscovery = (response: unknown) =>
  parse(response, discoverySchema, 'Resource discovery');

export const parseDittoeResourceFields = (response: unknown) =>
  parse(response, fieldsSchema, 'Resource field discovery');

export const assertDittoeDiscoveryContext = (
  discovery: DittoeResourceDiscovery,
  customerServerId: number,
  role: DittoeConnectionRole
) => {
  const identityKeys = [
    ...discovery.presentation.identity_property_keys,
  ].sort();
  const resourceKeys = new Set<string>();
  const resourceContextIsValid = discovery.resources.every((resource) => {
    const key = qualifiedResourceKey(resource.reference);
    const referenceIdentityKeys = Object.keys(
      resource.reference.identity_properties
    ).sort();
    if (resourceKeys.has(key)) return false;
    resourceKeys.add(key);
    return (
      resource.reference.customer_server_id === customerServerId &&
      JSON.stringify(referenceIdentityKeys) === JSON.stringify(identityKeys)
    );
  });
  const strategyIsValid = discovery.strategy.options.some(
    (strategy) => strategy.id === discovery.strategy.default_id
  );
  const targetDefinitionIsValid =
    discovery.capabilities.new_target_definition ===
    Boolean(discovery.target_definition);
  if (
    discovery.connection.customer_server_id !== customerServerId ||
    discovery.role !== role ||
    !resourceContextIsValid ||
    !strategyIsValid ||
    !targetDefinitionIsValid
  ) {
    throw new DittoeContractError(
      'DISCOVERY_CONTEXT_MISMATCH',
      'Resource discovery returned data for a different connection or role.'
    );
  }
  return discovery;
};

export const assertDittoeFieldsContext = (
  result: DittoeResourceFields,
  reference: DittoeResourceReference
) => {
  if (
    qualifiedResourceKey(result.resource_reference) !==
    qualifiedResourceKey(reference)
  ) {
    throw new DittoeContractError(
      'DISCOVERY_CONTEXT_MISMATCH',
      'Resource field discovery returned data for a different resource.'
    );
  }
  return result;
};

export const qualifiedResourceKey = (reference: DittoeResourceReference) => {
  const identity = Object.entries(reference.identity_properties).sort(
    ([left], [right]) => (left < right ? -1 : left > right ? 1 : 0)
  );
  return JSON.stringify([
    reference.customer_server_id,
    reference.resource_name,
    identity,
  ]);
};

export const dittoeDiscoveryCacheKey = (
  projectId: string | null | undefined,
  customerServerId: number | null | undefined,
  role: DittoeConnectionRole
) =>
  projectId && customerServerId
    ? ([
        'get_dittoe_resource_discovery',
        DITTOE_DISCOVERY_CONTRACT_VERSION,
        projectId,
        customerServerId,
        role,
      ] as const)
    : null;

export const dittoeFieldsCacheKey = (
  projectId: string | null | undefined,
  role: DittoeConnectionRole,
  reference: DittoeResourceReference | null | undefined
) =>
  projectId && reference
    ? ([
        'get_dittoe_resource_fields',
        DITTOE_DISCOVERY_CONTRACT_VERSION,
        projectId,
        role,
        qualifiedResourceKey(reference),
      ] as const)
    : null;
