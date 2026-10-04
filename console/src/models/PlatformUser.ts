import { z } from 'zod';
import User from './User';

const platformUserDraftSchema = z.object({
  displayName: z.string().trim().min(1, 'Name is required.'),
  email: z
    .string()
    .trim()
    .email('Enter a valid email address.')
    .transform((value) => value.toLowerCase()),
  jobTitle: z.string().trim(),
});

export interface PlatformUserDraft {
  displayName: string;
  email: string;
  jobTitle: string;
}

export interface PlatformUserCreateInput {
  principal_type: 'human_user';
  display_name: string;
  email: string;
  auth_provider: 'keycloak';
  is_human: true;
  is_internal: false;
  job_title?: string;
}

export interface PlatformUserCreateParams extends PlatformUserCreateInput {
  principal_id: string;
}

export type PlatformUserDraftField = keyof PlatformUserDraft;

export type PlatformUserDraftErrors = Partial<
  Record<PlatformUserDraftField, string>
>;

export type PlatformUserDraftValidation =
  | {
      success: true;
      params: PlatformUserCreateInput;
    }
  | {
      success: false;
      errors: PlatformUserDraftErrors;
    };

export const emptyPlatformUserDraft = (): PlatformUserDraft => ({
  displayName: '',
  email: '',
  jobTitle: '',
});

export const validatePlatformUserDraft = (
  draft: PlatformUserDraft,
  existingUsers: User[]
): PlatformUserDraftValidation => {
  const result = platformUserDraftSchema.safeParse(draft);

  if (!result.success) {
    const errors: PlatformUserDraftErrors = {};
    for (const issue of result.error.issues) {
      const field = issue.path[0] as PlatformUserDraftField | undefined;
      if (field && errors[field] == null) {
        errors[field] = issue.message;
      }
    }
    return { success: false, errors };
  }

  const duplicate = existingUsers.some(
    (user) => user.email?.trim().toLowerCase() === result.data.email
  );
  if (duplicate) {
    return {
      success: false,
      errors: { email: 'A platform user with this email already exists.' },
    };
  }

  return {
    success: true,
    params: {
      principal_type: 'human_user',
      display_name: result.data.displayName,
      email: result.data.email,
      auth_provider: 'keycloak',
      is_human: true,
      is_internal: false,
      ...(result.data.jobTitle ? { job_title: result.data.jobTitle } : {}),
    },
  };
};
