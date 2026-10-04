// @vitest-environment jsdom
import { beforeEach, expect, it, vi } from 'vitest';
import { sendQuery } from '../hooks/useBackend';
import {
  readResourceDiscovery,
  startResourceDiscovery,
} from './discoveryProgress';

vi.mock('../hooks/useBackend', () => ({ sendQuery: vi.fn() }));
const requestId = '10000000-0000-4000-8000-000000000001';
const otherId = '10000000-0000-4000-8000-000000000002';
const catalog = {
  contract_version: 1,
  role: 'TARGET',
  connection: {
    customer_server_id: 2,
    supported_server_id: 1,
    name: 'Target',
    fads_type: 'Database',
  },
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
    resource_name_label: 'Table',
    resource_properties: [],
    identity_property_keys: [],
  },
  strategy: { default_id: 1, options: [{ id: 1, name: 'Insert' }] },
  target_definition: null,
  resources: [],
};
beforeEach(() => vi.resetAllMocks());

it('starts one correlated operation through the existing discovery service', async () => {
  vi.mocked(sendQuery).mockImplementation(async (_controller, payload) => ({
    requestId: payload.params.operation_request_id,
  }));
  const started = await startResourceDiscovery('project', 2, 'TARGET');
  expect(started.requestId).toMatch(/^[a-f0-9-]{36}$/);
  expect(sendQuery).toHaveBeenCalledTimes(1);
  expect(sendQuery).toHaveBeenCalledWith(null, {
    type: 'get_dittoe_resource_discovery',
    params: {
      contract_version: 1,
      project_id: 'project',
      customer_server_id: 2,
      role: 'TARGET',
      operation_request_id: started.requestId,
    },
  });
});

it('preserves real messages/counts and validates the completed catalog context', async () => {
  vi.mocked(sendQuery).mockResolvedValue({
    requestId,
    completed: false,
    message: 'Listing tables in dataset sales',
    discoveredCount: 12,
  });
  expect(await readResourceDiscovery(requestId, 2, 'TARGET')).toMatchObject({
    discoveredCount: 12,
    message: 'Listing tables in dataset sales',
    discovery: undefined,
  });
  vi.mocked(sendQuery).mockResolvedValue({
    requestId,
    completed: true,
    success: true,
    message: 'Resource catalog loaded',
    discoveredCount: 0,
    discovery: catalog,
  });
  expect(
    (await readResourceDiscovery(requestId, 2, 'TARGET')).discovery?.resources
  ).toEqual([]);
  await expect(readResourceDiscovery(requestId, 3, 'TARGET')).rejects.toThrow();
  await expect(readResourceDiscovery(requestId, 2, 'SOURCE')).rejects.toThrow();
});

it.each([
  {
    requestId: otherId,
    completed: false,
    discoveredCount: 0,
    message: 'Wrong operation',
  },
  { requestId, completed: false, message: 'Missing count' },
  {
    requestId,
    completed: false,
    discoveredCount: -1,
    message: 'Invalid count',
  },
  {
    requestId,
    completed: false,
    interrupted: true,
    discoveredCount: 4,
    message: 'No recent progress',
  },
  {
    requestId,
    completed: true,
    success: false,
    message: 'Connection access failed',
  },
])(
  'rejects invalid, interrupted or failed status without starting another operation: $message',
  async (response) => {
    vi.mocked(sendQuery).mockResolvedValue(response);
    await expect(
      readResourceDiscovery(requestId, 2, 'TARGET')
    ).rejects.toThrow();
    expect(sendQuery).toHaveBeenCalledTimes(1);
    expect(vi.mocked(sendQuery).mock.calls[0][1].type).toBe(
      'get_dittoe_setup_status'
    );
  }
);

it('rejects a mismatched start acknowledgement without retrying', async () => {
  vi.mocked(sendQuery).mockResolvedValue({ requestId: otherId });
  await expect(startResourceDiscovery('project', 2, 'TARGET')).rejects.toThrow(
    'identity mismatch'
  );
  expect(sendQuery).toHaveBeenCalledTimes(1);
});
