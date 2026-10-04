const POSTGRES_IDENTIFIER_PATTERN = /^[A-Za-z_][A-Za-z0-9_]*$/;

export const POSTGRES_IDENTIFIER_MAX_LENGTH = 63;

export function isValidPostgresIdentifier(value: string) {
  return (
    value.length > 0 &&
    value.length <= POSTGRES_IDENTIFIER_MAX_LENGTH &&
    POSTGRES_IDENTIFIER_PATTERN.test(value)
  );
}

export function getPostgresIdentifierError(value: string) {
  if (!value) {
    return null;
  }
  if (value.length > POSTGRES_IDENTIFIER_MAX_LENGTH) {
    return `Schema names must be ${POSTGRES_IDENTIFIER_MAX_LENGTH} characters or fewer.`;
  }
  if (!POSTGRES_IDENTIFIER_PATTERN.test(value)) {
    return 'Use letters, numbers, and underscores only; start with a letter or underscore.';
  }
  return null;
}
