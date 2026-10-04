import dotenv from 'dotenv';
import fs from 'fs';
import path from 'path';
import process from 'process';
import { fileURLToPath } from 'url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const parsePublicRuntimeConfig = () => {
  const publicConfigPath = path.join(__dirname, '..', 'public', 'config.js');
  if (!fs.existsSync(publicConfigPath)) {
    return {};
  }

  const configContent = fs.readFileSync(publicConfigPath, 'utf8');
  const match = configContent.match(
    /window\.__RUNTIME_CONFIG__\s*=\s*(\{[\s\S]*\});?/
  );
  if (!match) {
    return {};
  }

  try {
    return Function(`"use strict"; return (${match[1]});`)();
  } catch {
    return {};
  }
};

// Load .env file if it exists
const envPath = path.join(__dirname, '..', '.env');
if (fs.existsSync(envPath)) {
  dotenv.config({ path: envPath });
}

const distPath = path.join(__dirname, '..', 'dist', 'config.js');
const defaultConfig = parsePublicRuntimeConfig();

const config = {
  VITE_BACKEND_SERVICES_URI:
    process.env.VITE_BACKEND_SERVICES_URI ||
    defaultConfig.VITE_BACKEND_SERVICES_URI ||
    '',
  VITE_CONSOLE_ID:
    process.env.VITE_CONSOLE_ID || defaultConfig.VITE_CONSOLE_ID || '',
  VITE_CONSOLE_SLUG:
    process.env.VITE_CONSOLE_SLUG || defaultConfig.VITE_CONSOLE_SLUG || '',
  VITE_QUERY_PATH:
    process.env.VITE_QUERY_PATH || defaultConfig.VITE_QUERY_PATH || '',
  VITE_EVENT_PATH:
    process.env.VITE_EVENT_PATH || defaultConfig.VITE_EVENT_PATH || '',
  VITE_CONSOLE_AUTH_MODE:
    process.env.VITE_CONSOLE_AUTH_MODE ||
    defaultConfig.VITE_CONSOLE_AUTH_MODE ||
    'oidc',
  VITE_FOUNDRY_QUERY_PATH:
    process.env.VITE_FOUNDRY_QUERY_PATH ||
    defaultConfig.VITE_FOUNDRY_QUERY_PATH ||
    '/foundry/query',
  VITE_FOUNDRY_EVENT_PATH:
    process.env.VITE_FOUNDRY_EVENT_PATH ||
    defaultConfig.VITE_FOUNDRY_EVENT_PATH ||
    '/foundry/event',
  VITE_KEYCLOAK_CLIENT_ID:
    process.env.VITE_KEYCLOAK_CLIENT_ID ||
    defaultConfig.VITE_KEYCLOAK_CLIENT_ID ||
    '',
  VITE_KEYCLOAK_REALM:
    process.env.VITE_KEYCLOAK_REALM || defaultConfig.VITE_KEYCLOAK_REALM || '',
  VITE_KEYCLOAK_URL:
    process.env.VITE_KEYCLOAK_URL || defaultConfig.VITE_KEYCLOAK_URL || '',
  VITE_SOCKET_URI:
    process.env.VITE_SOCKET_URI || defaultConfig.VITE_SOCKET_URI || '',
  VITE_SOCKET_SERVER_PATH:
    process.env.VITE_SOCKET_SERVER_PATH ||
    defaultConfig.VITE_SOCKET_SERVER_PATH ||
    '',
  VITE_BACKEND_LAMBDA_API_KEY:
    process.env.VITE_BACKEND_LAMBDA_API_KEY ||
    defaultConfig.VITE_BACKEND_LAMBDA_API_KEY ||
    '',
  VITE_BACKEND_LAMBDA_INSTANCE_ID:
    process.env.VITE_BACKEND_LAMBDA_INSTANCE_ID ||
    defaultConfig.VITE_BACKEND_LAMBDA_INSTANCE_ID ||
    '',
  VITE_BACKEND_LAMBDA_URI:
    process.env.VITE_BACKEND_LAMBDA_URI ||
    defaultConfig.VITE_BACKEND_LAMBDA_URI ||
    '',
  VITE_STRIPE_PUBLISHABLE_KEY:
    process.env.VITE_STRIPE_PUBLISHABLE_KEY ||
    defaultConfig.VITE_STRIPE_PUBLISHABLE_KEY ||
    '',
  VITE_ENABLE_DEBUG:
    process.env.VITE_ENABLE_DEBUG || defaultConfig.VITE_ENABLE_DEBUG || 'false',
  VITE_REGISTRATION_REQUIRED:
    process.env.VITE_REGISTRATION_REQUIRED ||
    defaultConfig.VITE_REGISTRATION_REQUIRED ||
    'false',
  VITE_REGISTRATION_PATH:
    process.env.VITE_REGISTRATION_PATH ||
    defaultConfig.VITE_REGISTRATION_PATH ||
    '/ea-registration',
};

const configContent = `// Runtime configuration - This file can be modified after build
window.__RUNTIME_CONFIG__ = ${JSON.stringify(config, null, 2)};
`;

fs.writeFileSync(distPath, configContent, 'utf8');
console.log(
  '✓ Generated config.js in dist folder with env or public/config.js fallbacks'
);
