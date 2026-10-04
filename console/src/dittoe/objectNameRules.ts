import { z } from 'zod';

export const objectNameRulesSchema = z.object({
  min_length: z.number().int().min(0).max(4096),
  max_length: z.number().int().min(0).max(4096),
  allowed_characters: z.string().min(1).max(256),
  message: z.string().min(1),
}).strict().refine((rules) => rules.min_length <= rules.max_length);

export type ObjectNameRules = z.infer<typeof objectNameRulesSchema>;

/** Same literal-character/UTF-16 rules as the connector ancestor; no regex evaluation. */
export function objectNameError(value: string, rules?: ObjectNameRules): string | null {
  if (!rules) return null;
  if (value.length < rules.min_length || value.length > rules.max_length) return rules.message;
  for (let index = 0; index < value.length; index++) {
    if (!rules.allowed_characters.includes(value[index])) return rules.message;
  }
  return null;
}
