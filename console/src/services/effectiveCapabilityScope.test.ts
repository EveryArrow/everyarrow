import { describe, expect, it } from 'vitest';
import {
  parseEffectiveCapabilities,
  recordedScope,
} from './effectiveCapabilityScope';
const scope = { consoleId: 'console', projectId: null };
const grant = {
  assignment_id: 'assignment',
  principal_id: 'principal',
  role_id: 'role',
  role_name: 'Role',
  role_capability_mapping_id: 'mapping',
  capability_id: 'capability',
  capability_name: 'capability',
  capability_namespace: null,
  source_secured_object_type_name: null,
  source_secured_item: null,
  scope_kind: 'CUSTOMER',
  customer_id: 'customer',
};
const page = {
  principalId: 'principal',
  customerId: 'customer',
  consoleId: 'console',
  projectId: null,
  evidence: 'recorded-grants',
  capabilities: [grant],
};
describe('effective grant scope boundary', () => {
  it('accepts omitted nullable HTTP members while requiring the principal', () => {
    const wire = JSON.parse(
      JSON.stringify(page, (_key, v) => (v === null ? undefined : v))
    );
    expect(
      parseEffectiveCapabilities(wire, 'principal', scope)[0]
        .capability_namespace
    ).toBeNull();
    delete wire.principalId;
    expect(() =>
      parseEffectiveCapabilities(wire, 'principal', scope)
    ).toThrow();
  });
  it('keeps customer grants outside a project and accepts inherited grants within one', () => {
    expect(parseEffectiveCapabilities(page, 'principal', scope)).toHaveLength(
      1
    );
    expect(
      parseEffectiveCapabilities(
        { ...page, projectId: 'project' },
        'principal',
        { ...scope, projectId: 'project' }
      )
    ).toHaveLength(1);
  });
  it.each([
    { principalId: 'other' },
    { consoleId: 'other' },
    { projectId: 'other' },
    { evidence: 'authorized' },
    { capabilities: [{ ...grant, customer_id: 'other' }] },
    {
      capabilities: [{ ...grant, scope_kind: 'PROJECT', project_id: 'other' }],
    },
    { capabilities: [{ ...grant, scope_kind: 'UNKNOWN' }] },
  ])('rejects inconsistent scope and unsupported decision claims', (change) => {
    expect(() =>
      parseEffectiveCapabilities({ ...page, ...change }, 'principal', scope)
    ).toThrow();
  });
  it('does not describe missing scope as global', () =>
    expect(recordedScope()).toBe('Unresolved scope'));
});
