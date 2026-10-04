type TokenClaims = Record<string, unknown> | undefined;

export const foundryPrincipalResolutionParams = (
  tokenClaims: TokenClaims,
  localServiceProxy: boolean
): Record<string, string> => {
  const authProviderId =
    typeof tokenClaims?.sub === 'string'
      ? tokenClaims.sub
      : typeof tokenClaims?.auth_provider_id === 'string'
        ? tokenClaims.auth_provider_id
        : null;
  const email =
    typeof tokenClaims?.email === 'string' ? tokenClaims.email : null;

  if (!authProviderId && !email) {
    if (localServiceProxy) {
      return {};
    }
    throw new Error('Unable to resolve authenticated API Builder customer.');
  }

  return {
    ...(authProviderId ? { auth_provider_id: authProviderId } : {}),
    ...(email ? { email } : {}),
  };
};

export const foundryAuthorizationHeaders = (
  localServiceProxy: boolean,
  token: string | undefined
): Record<string, string> | undefined => {
  if (localServiceProxy) {
    return undefined;
  }
  if (!token) {
    throw new Error('API Builder authentication token is missing.');
  }

  const authorization = `Bearer ${token}`;
  return {
    Authorization: authorization,
    'X-EveryArrow-Authorization': authorization,
  };
};
