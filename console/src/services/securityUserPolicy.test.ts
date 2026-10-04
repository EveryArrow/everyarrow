import { describe, expect, it } from 'vitest';
import User from '../models/User';
import {
  canDeleteUserRow,
  isSecurityDeleteDisabled,
  isUserDeletable,
  selectedUserPolicy,
} from './securityUserPolicy';

const protectedUser: User = {
  principal_id: 'protected-id',
  is_bootstrap_principal: true,
  is_deletable: false,
};

const eligibleUser: User = {
  principal_id: 'eligible-id',
  is_bootstrap_principal: false,
  is_deletable: true,
};

describe('Security user deletion policy', () => {
  it('disables both toolbar and row deletion for a protected principal', () => {
    const selection = selectedUserPolicy(protectedUser);

    expect(isUserDeletable(protectedUser)).toBe(false);
    expect(canDeleteUserRow({ row: { data: protectedUser } })).toBe(false);
    expect(isSecurityDeleteDisabled('users', selection)).toBe(true);
  });

  it('allows both deletion entry points for an eligible principal', () => {
    const selection = selectedUserPolicy(eligibleUser);

    expect(isUserDeletable(eligibleUser)).toBe(true);
    expect(canDeleteUserRow({ row: { data: eligibleUser } })).toBe(true);
    expect(isSecurityDeleteDisabled('users', selection)).toBe(false);
  });

  it('fails closed when a legacy response omits the server policy', () => {
    const legacyUser: User = { principal_id: 'legacy-id' };

    expect(canDeleteUserRow({ row: { data: legacyUser } })).toBe(false);
    expect(
      isSecurityDeleteDisabled('users', selectedUserPolicy(legacyUser))
    ).toBe(true);
  });
});
