export interface RegistrationStatus {
  registered: boolean;
}

export async function getRegistrationStatus(
  registrationPath: string,
  signal?: AbortSignal
): Promise<RegistrationStatus> {
  const path = registrationPath.trim() || '/ea-registration';
  if (!path.startsWith('/') || path.startsWith('//')) {
    throw new Error('Registration path is invalid.');
  }
  const response = await fetch(`${path.replace(/\/+$/, '')}/status`, {
    method: 'GET',
    credentials: 'same-origin',
    redirect: 'error',
    ...(signal ? { signal } : {}),
  });
  if (!response.ok) throw new Error('Unable to verify installation activation.');
  const body: unknown = await response.json();
  if (!body || typeof body !== 'object' || !('registered' in body) || typeof body.registered !== 'boolean') {
    throw new Error('Invalid installation status response.');
  }
  return { registered: body.registered };
}
