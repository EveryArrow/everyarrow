export interface MFARequiredService {
  serviceType: string;
  requiredACR: string;
}

// ACR Level constants
export const ACR_LEVELS = {
  LEVEL_1: '1', // Basic authentication (initial login)
  LEVEL_2: '2', // MFA authentication (step-up)
} as const;

// Pipeline and orchestration actions rely on the authenticated session and
// backend authorization; the console does not require an MFA step-up.
export const MFA_REQUIRED_SERVICES: MFARequiredService[] = [];

/**
 * Check if a service type requires MFA
 * @param serviceType - The type of service being called
 * @returns boolean indicating if MFA is required
 */
export const requiresMFA = (serviceType: string): boolean => {
  return MFA_REQUIRED_SERVICES.some(
    (service) => service.serviceType === serviceType
  );
};

/**
 * Get the required ACR level for a service type
 * @param serviceType - The type of service being called
 * @returns The required ACR level or null if not found
 */
export const getRequiredACR = (serviceType: string): string | null => {
  const service = MFA_REQUIRED_SERVICES.find(
    (s) => s.serviceType === serviceType
  );
  return service ? service.requiredACR : null;
};

/**
 * Validate MFA for a service type before performing an action
 * This is useful for validating MFA before opening dialogs/wizards
 * @param serviceType - The type of service that will be called
 * @param token - The current authentication token
 * @returns Object with isValid boolean and requiredACR if validation fails
 */
export const validateMFAForService = (
  serviceType: string,
  token: string | undefined
): { isValid: boolean; requiredACR: string | null } => {
  if (!requiresMFA(serviceType)) {
    return { isValid: true, requiredACR: null };
  }

  const requiredACR = getRequiredACR(serviceType);
  if (!requiredACR || !token) {
    return { isValid: false, requiredACR };
  }

  try {
    const payload = JSON.parse(atob(token.split('.')[1]));
    const currentACR = payload.acr || null;
    
    if (!currentACR) {
      return { isValid: false, requiredACR };
    }

    const currentLevel = parseInt(currentACR, 10);
    const requiredLevel = parseInt(requiredACR, 10);

    const isValid =
      !isNaN(currentLevel) &&
      !isNaN(requiredLevel) &&
      currentLevel >= requiredLevel;

    return { isValid, requiredACR: isValid ? null : requiredACR };
  } catch (error) {
    console.error('Failed to parse token:', error);
    return { isValid: false, requiredACR };
  }
};
