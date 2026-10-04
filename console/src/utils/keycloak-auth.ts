import Keycloak from 'keycloak-js';
import { getRuntimeConfig } from '../config/runtimeConfig';

let keycloakInstance: Keycloak | null = null;

export const initKeycloak = () => {
  if (!keycloakInstance) {
    keycloakInstance = new Keycloak({
      url: getRuntimeConfig('VITE_KEYCLOAK_URL'),
      realm: getRuntimeConfig('VITE_KEYCLOAK_REALM'),
      clientId: getRuntimeConfig('VITE_KEYCLOAK_CLIENT_ID'),
    });
  }
  return keycloakInstance;
};

const keycloak = initKeycloak();

export default keycloak;
