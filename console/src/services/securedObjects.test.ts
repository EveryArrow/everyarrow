import { describe, expect, it, vi } from 'vitest';
import {
  loadSecuredObjects,
  parseSecuredObjects,
  type SecuredObjectsQuery,
} from './securedObjects';
import { sendQuery } from '../hooks/useBackend';

vi.mock('../hooks/useBackend', () => ({ sendQuery: vi.fn() }));
const consoleId = '00000000-0000-4000-8000-000000000001';
const customerId = '00000000-0000-4000-8000-000000000002';
const projectId = '00000000-0000-4000-8000-000000000003';
const query: SecuredObjectsQuery = {
  objectClass: 'console-zone-item',
  console_id: consoleId,
  project_id: null,
  search: '',
  protection: 'all',
  offset: 0,
  limit: 25,
};
const row = {
  id: consoleId,
  identity: 'nav.security',
  name: 'Security',
  owner: 'Console',
  scope: 'console',
  projectId: null,
  active: true,
  protectionMode: 'authenticated',
  protectionBasis: 'No required rows',
  kind: 'ROUTE',
  scalarRequirement: null,
  editPath: null,
  details: {},
  requirements: [],
  requirementsTruncated: false,
  roleGrants: [],
  roleGrantsTruncated: false,
};
const response = () => ({
  objectClass: query.objectClass,
  consoleId,
  customerId,
  projectId: null,
  offset: 0,
  limit: 25,
  hasMore: false,
  rows: [{ ...row }],
});

describe('secured object response boundary', () => {
  it('normalizes nullable HTTP members without inventing required identities', () => {
    const wire = JSON.parse(
      JSON.stringify(response(), (_key, v) => (v === null ? undefined : v))
    );
    expect(parseSecuredObjects(wire, query)).toEqual(response());
    delete wire.rows[0].identity;
    expect(() => parseSecuredObjects(wire, query)).toThrow();
  });
  it.each(['console-zone-item', 'registered-event'] as const)(
    'keeps actual %s objects without explicit requirements',
    (objectClass) => {
      const page = response();
      expect(
        parseSecuredObjects({ ...page, objectClass }, { ...query, objectClass })
          .rows[0].requirements
      ).toEqual([]);
    }
  );
  it.each([
    undefined,
    null,
    [],
    {},
    { status: 'error', message: 'Denied' },
    { ...response(), rows: 'invalid' },
    { ...response(), rows: [{ ...row, protectionMode: 'allow' }] },
    {
      ...response(),
      rows: [{ ...row, requirements: [{ key: 'x', required: 'true' }] }],
    },
    { ...response(), rows: [{ ...row, editPath: 'https://evil.invalid' }] },
  ])('rejects malformed or denied payloads', (value) =>
    expect(() => parseSecuredObjects(value, query)).toThrow()
  );
  it('rejects another console, project, page or object class', () => {
    for (const changes of [
      { consoleId: customerId },
      { projectId },
      { offset: 25 },
      { objectClass: 'registered-event' },
    ]) {
      expect(() =>
        parseSecuredObjects({ ...response(), ...changes }, query)
      ).toThrow(/scope or page/);
    }
  });
  it('rejects leaked role grant scope and duplicate object identities', () => {
    const grant = {
      roleId: projectId,
      roleName: 'Role',
      capabilityKey: 'inspect',
      scope: 'CUSTOMER',
      customerId: projectId,
      consoleId,
    };
    expect(() =>
      parseSecuredObjects(
        { ...response(), rows: [{ ...row, roleGrants: [grant] }] },
        query
      )
    ).toThrow();
    expect(() =>
      parseSecuredObjects({ ...response(), rows: [row, row] }, query)
    ).toThrow();
  });
  it('sends explicit scope, bounded pagination and filters through the existing query transport', async () => {
    const scoped = {
      ...query,
      project_id: projectId,
      search: 'console',
      protection: 'authenticated' as const,
    };
    vi.mocked(sendQuery).mockResolvedValueOnce({ ...response(), projectId });
    const controller = new AbortController();
    await loadSecuredObjects(scoped, controller);
    expect(sendQuery).toHaveBeenCalledWith(controller, {
      type: 'get_secured_objects',
      params: scoped,
    });
  });
  it('preserves denied transport errors', async () => {
    vi.mocked(sendQuery).mockRejectedValueOnce(new Error('Access denied'));
    await expect(
      loadSecuredObjects(query, new AbortController())
    ).rejects.toThrow('Access denied');
  });
});
