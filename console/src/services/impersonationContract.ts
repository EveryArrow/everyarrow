import { z } from 'zod';
import { unwrapResponse } from '../utils/unwrapResponse';

const profile = z.object({
  principal_id: z.string().uuid(),
  customer_id: z.string().uuid(),
  display_name: z.string().min(1).max(200),
});
const idle = z.object({
  status: z.literal('none'),
  can_start: z.boolean(),
  administrator: profile,
});
const delegated = z
  .object({
    status: z.enum(['active', 'invalid']),
    can_start: z.literal(false),
    administrator: profile,
    session_id: z.string().uuid(),
    administrator_id: z.string().uuid(),
    effective_principal_id: z.string().uuid(),
    customer_id: z.string().uuid(),
    expires_at: z
      .string()
      .min(1)
      .refine((value) => Number.isFinite(Date.parse(value))),
    effective_user: profile,
  })
  .superRefine((value, ctx) => {
    if (
      value.administrator_id !== value.administrator.principal_id ||
      value.effective_principal_id !== value.effective_user.principal_id ||
      value.administrator_id === value.effective_principal_id ||
      value.customer_id !== value.administrator.customer_id ||
      value.customer_id !== value.effective_user.customer_id
    ) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        message: 'Inconsistent session identity or scope',
      });
    }
  });
const schema = z.union([idle, delegated]);
export type ImpersonationStatus = z.infer<typeof schema>;
export type ImpersonationProfile = z.infer<typeof profile>;
export const parseImpersonationStatus = (
  value: unknown
): ImpersonationStatus => {
  const parsed = schema.safeParse(unwrapResponse(value));
  if (!parsed.success)
    throw new Error(
      'The server returned an invalid impersonation status. Access remains paused.'
    );
  return parsed.data;
};
export const identityKey = (status: ImpersonationStatus) =>
  status.status === 'none'
    ? `administrator:${status.administrator.principal_id}:${status.administrator.customer_id}`
    : `session:${status.session_id}:${status.effective_principal_id}:${status.customer_id}`;
export const CONTROL_PATHS = {
  start: '/security/impersonation/start',
  status: '/security/impersonation/status',
  end: '/security/impersonation/end',
} as const;
export const isImpersonationControl = (url: string | undefined) =>
  Object.values(CONTROL_PATHS).some((path) => path === url);
