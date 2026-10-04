import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Server } from '../models/everyarrow/Server';
import type { Resource } from '../models/everyarrow/Resource';

const state = vi.hoisted(() => ({
  post: vi.fn(), mutate: vi.fn(), consoleQuery: vi.fn(), customer: 'customer-1' as string | undefined,
  key: null as unknown, fetcher: null as unknown,
}));
vi.mock('swr', () => ({ mutate: state.mutate, default: (key: unknown, fetcher: unknown) => {
  if (key === 'console-foundry-customer-id') return { data: state.customer, isLoading: !state.customer };
  state.key = key; state.fetcher = fetcher;
  return { data: undefined, isLoading: false };
} }));
vi.mock('./useBackend', () => ({
  axiosClient: { post: state.post }, sendQuery: state.consoleQuery, usesLocalServiceProxy: () => true,
}));
vi.mock('../config/runtimeConfig', () => ({ getOptionalRuntimeConfig: () => undefined, getRuntimeConfig: () => 'console-1' }));
vi.mock('../utils/keycloak-auth', () => ({ default: {} }));
vi.mock('sonner', () => ({ toast: { error: vi.fn() } }));
import { deleteFoundrySurface, createFoundryProject, useFoundryResourceFields, useFoundryServerResources } from './useFoundryConsole';

const server = { name: 'Saved', connectionDetails: { password: 'must-not-send' } } as unknown as Server;
const resource: Resource = { resourceID: 1, resourceName: 'items', resourceProperties: { schema: 'public' }, server, serverType: server.type, fields: [], strategy: '' };
const fetchCaptured = () => (state.fetcher as (key: unknown) => Promise<unknown>)(state.key);

describe('Foundry resource routing', () => {
  beforeEach(() => { vi.clearAllMocks(); state.customer = 'customer-1'; state.key = null; });
  it('loads tables through Foundry using the saved connection ID', async () => {
    state.post.mockResolvedValue({ data: { success: true, data: [resource] } });
    useFoundryServerResources(server, 7);
    expect(await fetchCaptured()).toEqual([resource]);
    expect(state.post).toHaveBeenCalledWith('/foundry/query', {
      type: 'get_server_resources', params: { customer_server_id: 7, customer_id: 'customer-1', console_id: 'console-1' },
    }, {});
    expect(state.consoleQuery).not.toHaveBeenCalled();
    expect(JSON.stringify(state.post.mock.calls)).not.toContain('must-not-send');
  });
  it('loads columns through the same saved-ID boundary without embedded credentials', async () => {
    state.post.mockResolvedValue({ data: { success: true, data: [{ name: 'id' }] } });
    useFoundryResourceFields(resource, server, 7);
    expect(await fetchCaptured()).toEqual([{ name: 'id' }]);
    const [path, request] = state.post.mock.calls[0]!;
    expect(path).toBe('/foundry/query');
    expect(request.type).toBe('get_resource_fields');
    expect(request.params.customer_server_id).toBe(7);
    expect(request.params.resource.server).toBeUndefined();
    expect(JSON.stringify(request)).not.toContain('must-not-send');
  });
  it('keeps column retrieval lazy and waits for customer resolution', () => {
    useFoundryResourceFields(null, null, 7);
    expect(state.key).toBeNull();
    state.customer = undefined;
    useFoundryServerResources(server, 7);
    expect(state.key).toBeNull();
    expect(state.post).not.toHaveBeenCalled();
  });
  it('preserves the Foundry error instead of returning an empty resource list', async () => {
    state.post.mockResolvedValue({ data: { success: false, message: 'Connection unavailable' } });
    useFoundryServerResources(server, 7);
    await expect(fetchCaptured()).rejects.toThrow('Connection unavailable');
  });
});

describe('API surface mutations', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    state.consoleQuery.mockResolvedValue({ success:true, data:{customer_id:'customer-1'} });
    state.post.mockResolvedValue({data:{success:true,data:{deleted:true}}});
  });
  it('deletes only the selected surface and invalidates cached table ownership', async () => {
    await deleteFoundrySurface('project-1','surface-1', state.mutate);
    expect(state.post).toHaveBeenCalledWith('/foundry/event', {
      type:'delete_foundry_surface',params:{project_id:'project-1',surface_id:'surface-1',customer_id:'customer-1',console_id:'console-1'},
    },{});
    expect(state.mutate).toHaveBeenCalledOnce();
    const filter=state.mutate.mock.calls[0]![0] as (key:unknown)=>boolean;
    expect(filter(['get_server_resources',{}])).toBe(true);
    expect(filter(['unrelated',{}])).toBe(false);
  });
  it('requires a surface before sending a deletion', async () => {
    await expect(deleteFoundrySurface('project-1','', state.mutate)).rejects.toThrow('Select an API surface');
    expect(state.post).not.toHaveBeenCalled();
  });
  it('sends surface name and description independently of the project name', async () => {
    await createFoundryProject({project_id:'project-1',project_name:'Platform project',surface_name:'Sales',description:'Customer API',customer_server_id:7});
    expect(state.post.mock.calls[0]![1]).toEqual(expect.objectContaining({params:expect.objectContaining({project_name:'Platform project',surface_name:'Sales',description:'Customer API'})}));
  });
});
