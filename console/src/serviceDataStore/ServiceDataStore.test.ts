import { describe, expect, it } from 'vitest';
import { ServiceDataStore } from './ServiceDataStore';
import type {
  ServiceBinding,
  ServiceDataRow,
  ServiceDataStoreClient,
  ServiceDataStoreDefinition,
} from './types';

interface TestRow extends ServiceDataRow {
  id: number;
  name: string;
  status: string;
  amount: number;
  department?: string;
}

class FakeClient implements ServiceDataStoreClient {
  calls: Array<{
    binding: ServiceBinding;
    params: ServiceDataRow;
    controller?: AbortController;
  }> = [];
  failForIds = new Set<number>();

  constructor(private readonly retrieveResponse: unknown) {}

  async execute(
    binding: ServiceBinding,
    params: ServiceDataRow,
    controller?: AbortController
  ): Promise<unknown> {
    this.calls.push(
      controller ? { binding, params, controller } : { binding, params }
    );

    if (binding.type === 'test.retrieve') {
      return this.retrieveResponse;
    }

    if (typeof params.id === 'number' && this.failForIds.has(params.id)) {
      throw new Error(`failed ${params.id}`);
    }

    return { ok: true };
  }
}

const definition: ServiceDataStoreDefinition<TestRow> = {
  name: 'testRows',
  key: ['id'],
  services: {
    retrieve: { type: 'test.retrieve' },
    create: { type: 'test.create', channel: 'event' },
    update: { type: 'test.update', channel: 'event' },
    delete: { type: 'test.delete', channel: 'event' },
  },
  columns: [
    { field: 'name', sortable: true, filterable: true },
    { field: 'status', groupable: true },
    { field: 'amount', type: 'number' },
  ],
};

const rows: TestRow[] = [
  {
    id: 1,
    name: 'Bravo',
    status: 'active',
    amount: 20,
    department: 'Sales',
  },
  {
    id: 2,
    name: 'Alpha',
    status: 'paused',
    amount: 10,
    department: 'Sales',
  },
  {
    id: 3,
    name: 'Charlie',
    status: 'active',
    amount: 30,
    department: 'Ops',
  },
];

describe('ServiceDataStore', () => {
  it.each([1, 2, 3, 4])('fills window %i across schema-limited server pages', async (page) => {
    const calls: ServiceDataRow[] = [];
    const pagedDefinition = { ...definition, services: { ...definition.services, retrieve: {
      ...definition.services.retrieve, requestSchema: { properties: { page_size: { maximum: 200 } } },
    } } };
    const store = new ServiceDataStore(pagedDefinition, { execute: async (_binding, params) => {
      calls.push(params);
      const size = Number(params.page_size);
      const currentPage = Number(params.page);
      const offset = (currentPage - 1) * size;
      return { data: Array.from({ length: Math.min(size, Math.max(0, 525 - offset)) }, (_, index) => ({
        ...rows[0], id: offset + index,
      })), pagination: { page: currentPage, page_size: size, total_items: 525, total_pages: Math.ceil(525 / size),
        has_previous: currentPage > 1, has_next: currentPage < Math.ceil(525 / size) } };
    } });
    await store.retrieve({ page, page_size: 250, 'filter.enabled': false });
    const expectedCount = Math.min(250, Math.max(0, 525 - (page - 1) * 250));
    expect(store.rows().map((row) => row.id)).toEqual(Array.from({ length: expectedCount }, (_, index) => (page - 1) * 250 + index));
    expect(calls.every((call) => call.page_size === 200 && call['filter.enabled'] === false)).toBe(true);
    expect(store.getPagination()).toMatchObject({ page, page_size: 250, total_items: 525, total_pages: 3 });
  });

  it('does not publish partial rows when a later fill batch fails', async () => {
    let fail = false;
    const pagedDefinition = { ...definition, services: { ...definition.services, retrieve: {
      ...definition.services.retrieve, requestSchema: { properties: { page_size: { maximum: 2 } } },
    } } };
    const store = new ServiceDataStore(pagedDefinition, { execute: async (_binding, params) => {
      if (fail && params.page === 2) throw new Error('batch failed');
      return { data: rows.slice(0, 2), pagination: {
        page: 1, page_size: 2, total_items: 3, total_pages: 2, has_previous: false, has_next: true,
      } };
    } });
    await store.retrieve({ page: 1, page_size: 2 });
    store.update(1, { name: 'unsaved' });
    const before = store.rows();
    fail = true;
    await expect(store.retrieve({ page: 1, page_size: 3 })).rejects.toThrow('batch failed');
    expect(store.rows()).toEqual(before);
    expect(store.dirtyState().updated).toHaveLength(1);
    expect(store.getPagination()?.page_size).toBe(2);
  });

  it('retains generated page metadata and clears it on a subsequent unpaged response', async () => {
    let response: unknown = {
      data: [rows[1]],
      pagination: { page: 2, page_size: 1, total_items: 3, total_pages: 3, has_previous: true, has_next: true },
    };
    const store = new ServiceDataStore(definition, { execute: async () => response });
    await store.retrieve({ page: 2, page_size: 1 });
    expect(store.rows()).toEqual([rows[1]]);
    expect(store.getPagination()).toMatchObject({ page: 2, total_items: 3 });
    const pagination = store.getPagination();
    if (pagination) pagination.total_items = 99;
    expect(store.getPagination()?.total_items).toBe(3);
    response = rows;
    await store.retrieve();
    expect(store.getPagination()).toBeUndefined();
  });

  it.each([
    { page: 1, total_items: 0, total_pages: 0, has_previous: false },
    { page: 10, total_items: 3, total_pages: 3, has_previous: true },
  ])('retains totals for an empty page: %j', async (pagination) => {
    const store = new ServiceDataStore(definition, new FakeClient({
      data: [], pagination: { ...pagination, page_size: 1, has_next: false },
    }));
    await store.retrieve();
    expect(store.getPagination()).toMatchObject(pagination);
    expect(store.rows()).toEqual([]);
  });

  it.each([
    { page: 0 }, { page_size: 0 }, { total_items: -1 }, { total_pages: 9 },
    { has_next: true }, { has_previous: true }, { page: '1' }, { total_items: 4 },
  ])('rejects inconsistent page metadata without replacing rows: %j', async (invalid) => {
    let response: unknown = rows;
    const store = new ServiceDataStore(definition, { execute: async () => response });
    await store.retrieve();
    response = {
      data: rows,
      pagination: { page: 1, page_size: 3, total_items: 3, total_pages: 1, has_previous: false, has_next: false, ...invalid },
    };
    await expect(store.retrieve()).rejects.toThrow(/pagination/);
    expect(store.rows()).toEqual(rows);
    expect(store.getPagination()).toBeUndefined();
  });

  it('does not let an older response replace the latest retrieval', async () => {
    const pending: Array<(value: unknown) => void> = [];
    const store = new ServiceDataStore(definition, {
      execute: () => new Promise((resolve) => pending.push(resolve)),
    });
    const older = store.retrieve({ page: 1 });
    const olderRejected = expect(older).rejects.toMatchObject({ name: 'AbortError' });
    const latest = store.retrieve({ page: 2 });
    pending[1]?.([rows[1]]);
    await latest;
    pending[0]?.([rows[0]]);
    await olderRejected;
    expect(store.rows()).toEqual([rows[1]]);
  });

  it('ignores a completed response when its caller cancelled the request', async () => {
    let complete: (value: unknown) => void = () => undefined;
    const store = new ServiceDataStore(definition, {
      execute: () => new Promise((resolve) => { complete = resolve; }),
    });
    const controller = new AbortController();
    const request = store.retrieve({}, controller);
    const rejected = expect(request).rejects.toMatchObject({ name: 'AbortError' });
    controller.abort();
    complete(rows);
    await rejected;
    expect(store.rows()).toEqual([]);
  });

  it.each([
    [rows[0], { name: 'missing key' }],
    [rows[0], rows[0]],
  ])('preserves data and edits when response keys are invalid: %j', async (...invalidRows) => {
    let response: unknown = rows;
    const store = new ServiceDataStore(definition, {
      execute: async () => response,
    });
    await store.retrieve();
    store.update(1, { name: 'unsaved edit' });
    const before = store.rows();
    const dirty = store.dirtyState();
    response = invalidRows;
    await expect(store.retrieve()).rejects.toThrow();
    expect(store.rows()).toEqual(before);
    expect(store.dirtyState()).toEqual(dirty);
  });

  it('implements the shared data store load contract with cancellation', async () => {
    const client = new FakeClient(rows);
    const store = new ServiceDataStore(definition, client);
    const controller = new AbortController();

    await expect(store.load(controller)).resolves.toHaveLength(3);
    expect(client.calls[0]?.controller).toBe(controller);
  });

  it('retrieves rows and applies local filter, sort, and group projections', async () => {
    const client = new FakeClient(rows);
    const store = new ServiceDataStore(definition, client);

    await store.retrieve({ status: 'active' });
    store.setFilter({ field: 'status', op: 'equals', value: 'active' });
    store.setSort({ field: 'name', dir: 'desc' });
    store.setGroup('department');

    expect(client.calls[0]).toMatchObject({
      binding: { type: 'test.retrieve' },
      params: { status: 'active' },
    });
    expect(store.viewRows().map((row) => row.name)).toEqual([
      'Charlie',
      'Bravo',
    ]);
    expect(store.groups()).toMatchObject([
      { field: 'department', key: 'Ops', count: 1 },
      { field: 'department', key: 'Sales', count: 1 },
    ]);
  });

  it.each([
    ['direct array', rows],
    ['rows envelope', { rows }],
    ['data envelope', { data: rows }],
    ['items envelope', { items: rows }],
  ])('accepts a %s response', async (_label, response) => {
    const store = new ServiceDataStore(definition, new FakeClient(response));

    await expect(store.retrieve()).resolves.toHaveLength(3);
  });

  it.each([
    ['unrecognized envelope', { results: rows }],
    ['scalar response', 'not rows'],
    ['scalar envelope value', { rows: 1 }],
    ['non-object array row', [rows[0], 2]],
    ['array-valued array row', [rows[0], ['invalid']]],
  ])(
    'rejects a malformed %s with the binding name',
    async (_label, response) => {
      const store = new ServiceDataStore(definition, new FakeClient(response));

      await expect(store.retrieve()).rejects.toThrow('test.retrieve');
    }
  );

  it('tracks insert, update, delete, and rejects changes', async () => {
    const store = new ServiceDataStore(definition, new FakeClient(rows));
    await store.retrieve();

    store.insert({
      id: 4,
      name: 'Delta',
      status: 'active',
      amount: 40,
    });
    store.update(1, { amount: 25 });
    store.delete(2);

    expect(store.dirtyState()).toMatchObject({
      inserted: [{ key: { id: 4 } }],
      updated: [{ key: { id: 1 }, changedFields: { amount: 25 } }],
      deleted: [{ key: { id: 2 } }],
    });

    store.rejectChanges();

    expect(store.rows().map((row) => row.id)).toEqual([1, 2, 3]);
    expect(store.dirtyState()).toEqual({
      inserted: [],
      updated: [],
      deleted: [],
    });
  });

  it('saves per-row CRUD calls and preserves failed dirty rows', async () => {
    const client = new FakeClient(rows);
    client.failForIds.add(3);
    const store = new ServiceDataStore(definition, client);
    await store.retrieve();

    store.insert({
      id: 4,
      name: 'Delta',
      status: 'active',
      amount: 40,
    });
    store.update(1, { amount: 25 });
    store.delete(3);

    const result = await store.save();

    expect(result.successes.map((success) => success.operation)).toEqual([
      'create',
      'update',
    ]);
    expect(result.failures).toHaveLength(1);
    expect(result.failures[0]).toMatchObject({
      operation: 'delete',
      key: { id: 3 },
    });
    expect(client.calls.slice(1).map((call) => call.binding.type)).toEqual([
      'test.create',
      'test.update',
      'test.delete',
    ]);
    expect(client.calls[2].params).toEqual({ id: 1, amount: 25 });
    expect(store.dirtyState()).toMatchObject({
      inserted: [],
      updated: [],
      deleted: [{ key: { id: 3 } }],
    });
  });
});
