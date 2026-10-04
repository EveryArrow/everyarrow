import { describe, expect, it, vi } from 'vitest';

vi.mock('../hooks/useBackend', () => ({
  sendEvent: vi.fn(),
}));

import {
  PlatformUserCreateInput,
  validatePlatformUserDraft,
} from './PlatformUser';
import { createPlatformUser } from '../services/platformUsers';

describe('validatePlatformUserDraft', () => {
  it('builds the canonical human principal payload', () => {
    const result = validatePlatformUserDraft(
      {
        displayName: '  Ada Lovelace  ',
        email: '  ADA@Example.com ',
        jobTitle: '  Data Architect  ',
      },
      []
    );

    expect(result).toEqual({
      success: true,
      params: {
        principal_type: 'human_user',
        display_name: 'Ada Lovelace',
        email: 'ada@example.com',
        auth_provider: 'keycloak',
        is_human: true,
        is_internal: false,
        job_title: 'Data Architect',
      },
    });
  });

  it('rejects an existing email without calling the backend', () => {
    const result = validatePlatformUserDraft(
      {
        displayName: 'Ada Lovelace',
        email: 'ADA@example.com',
        jobTitle: '',
      },
      [{ email: 'ada@example.com' }]
    );

    expect(result).toEqual({
      success: false,
      errors: {
        email: 'A platform user with this email already exists.',
      },
    });
  });

  it('returns field errors for missing or invalid input', () => {
    const result = validatePlatformUserDraft(
      {
        displayName: ' ',
        email: 'not-an-email',
        jobTitle: '',
      },
      []
    );

    expect(result).toEqual({
      success: false,
      errors: {
        displayName: 'Name is required.',
        email: 'Enter a valid email address.',
      },
    });
  });
});

describe('createPlatformUser', () => {
  const input: PlatformUserCreateInput = {
    principal_type: 'human_user',
    display_name: 'Ada Lovelace',
    email: 'ada@example.com',
    auth_provider: 'keycloak',
    is_human: true,
    is_internal: false,
  };

  it('uses the existing create_principal console route', async () => {
    const requester = vi.fn().mockResolvedValue({ id: 'principal-id' });

    await expect(
      createPlatformUser(input, requester, () => 'new-principal-id')
    ).resolves.toEqual({ id: 'principal-id' });
    expect(requester).toHaveBeenCalledWith(null, {
      type: 'create_principal',
      params: {
        principal_id: 'new-principal-id',
        ...input,
      },
    });
  });

  it('turns a logical service error into a rejected request', async () => {
    const requester = vi.fn().mockResolvedValue({
      status: 'error',
      message: 'Email already exists',
    });

    await expect(
      createPlatformUser(input, requester, () => 'new-principal-id')
    ).rejects.toThrow('Email already exists');
  });
});
