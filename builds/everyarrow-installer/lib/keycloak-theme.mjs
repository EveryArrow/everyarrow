import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

import {
  PLATFORM_IMAGES,
  PLATFORM_IMAGE_VERSIONS,
} from "./platform-images.mjs";
import {
  postgresComposeImageBlock,
} from "./runtime-image-contexts.mjs";

export const KEYCLOAK_VERSION = PLATFORM_IMAGE_VERSIONS.keycloak;
export const KEYCLOAK_BASE_IMAGE = PLATFORM_IMAGES.keycloak;
export const KEYCLOAK_THEME_NAME = "everyarrow";

const MODULE_DIR = path.dirname(fileURLToPath(import.meta.url));
const KEYCLOAK_SOURCE_DIR = path.resolve(MODULE_DIR, "..", "keycloak");

export async function copyKeycloakImageContext(targetDir) {
  const destinationDir = path.join(targetDir, "docker", "keycloak");
  const containerfile = await fs.readFile(
    path.join(KEYCLOAK_SOURCE_DIR, "Containerfile"),
    "utf8",
  );
  await fs.writeFile(
    path.join(destinationDir, "Containerfile"),
    containerfile.replace(
      "ARG KEYCLOAK_BASE_IMAGE",
      `ARG KEYCLOAK_BASE_IMAGE=${KEYCLOAK_BASE_IMAGE}`,
    ),
  );
  await fs.cp(
    path.join(KEYCLOAK_SOURCE_DIR, "themes"),
    path.join(destinationDir, "themes"),
    { recursive: true },
  );
}

export function keycloakRealmThemeScript() {
  return `$KC update realms/"$REALM" \\
  -s displayName=EveryArrow \\
  -s displayNameHtml=EveryArrow \\
  -s loginTheme="$LOGIN_THEME"`;
}

export function keycloakComposeServices() {
  return `  keycloak-postgres:
${postgresComposeImageBlock()}
    environment:
      POSTGRES_DB: keycloak
      POSTGRES_USER: keycloak
      POSTGRES_PASSWORD: \${KEYCLOAK_DB_PASSWORD}
    networks:
      - identity-internal
    volumes:
      - keycloak-postgres-data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U keycloak -d keycloak"]
      interval: 10s
      timeout: 5s
      retries: 12
    restart: always

  keycloak:
    image: everyarrow-keycloak:local
    pull_policy: build
    build:
      context: ./docker/keycloak
      dockerfile: Containerfile
      args:
        KEYCLOAK_BASE_IMAGE: ${KEYCLOAK_BASE_IMAGE}
    command: ["start", "--optimized"]
    depends_on:
      keycloak-postgres:
        condition: service_healthy
    environment:
      KC_BOOTSTRAP_ADMIN_USERNAME: \${KEYCLOAK_ADMIN}
      KC_BOOTSTRAP_ADMIN_PASSWORD: \${KEYCLOAK_ADMIN_PASSWORD}
      KC_DB: postgres
      KC_DB_URL: jdbc:postgresql://keycloak-postgres:5432/keycloak
      KC_DB_USERNAME: keycloak
      KC_DB_PASSWORD: \${KEYCLOAK_DB_PASSWORD}
      KC_HEALTH_ENABLED: "true"
      KC_METRICS_ENABLED: "true"
      KC_HTTP_ENABLED: "true"
      KC_HOSTNAME: http://localhost:\${KEYCLOAK_PORT}
      KC_HOSTNAME_STRICT: "true"
      KEYCLOAK_REALM: \${KEYCLOAK_REALM}
      KEYCLOAK_CLIENT_ID: \${KEYCLOAK_CLIENT_ID}
      EVERYARROW_OWNER_EMAIL: \${EVERYARROW_OWNER_EMAIL}
      EVERYARROW_OWNER_PASSWORD: \${EVERYARROW_OWNER_PASSWORD}
    networks:
      - default
      - identity-internal
    ports:
      - "127.0.0.1:\${KEYCLOAK_PORT}:8080"
    volumes:
      - ./docker/keycloak/bootstrap-keycloak.sh:/opt/keycloak/bootstrap-keycloak.sh:ro
    healthcheck:
      test: ["CMD-SHELL", "exec 3<>/dev/tcp/127.0.0.1/9000 || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 30
    security_opt:
      - no-new-privileges:true
    cap_drop:
      - ALL
    restart: always

  keycloak-bootstrap:
    image: everyarrow-keycloak:local
    pull_policy: never
    depends_on:
      keycloak:
        condition: service_healthy
    entrypoint: ["/bin/bash", "/opt/keycloak/bootstrap-keycloak.sh"]
    environment:
      KEYCLOAK_BASE_URL: http://keycloak:8080
      KEYCLOAK_ADMIN: \${KEYCLOAK_ADMIN}
      KEYCLOAK_ADMIN_PASSWORD: \${KEYCLOAK_ADMIN_PASSWORD}
      KEYCLOAK_REALM: \${KEYCLOAK_REALM}
      KEYCLOAK_CLIENT_ID: \${KEYCLOAK_CLIENT_ID}
      KEYCLOAK_LOGIN_THEME: \${KEYCLOAK_LOGIN_THEME}
      EVERYARROW_OWNER_EMAIL: \${EVERYARROW_OWNER_EMAIL}
      EVERYARROW_OWNER_PASSWORD: \${EVERYARROW_OWNER_PASSWORD}
      EVERYARROW_ENABLE_MFA: \${EVERYARROW_ENABLE_MFA}
      CONSOLE_PUBLIC_URL: http://localhost:\${CONSOLE_PORT}
    volumes:
      - ./docker/keycloak/bootstrap-keycloak.sh:/opt/keycloak/bootstrap-keycloak.sh:ro
      - ./docker/keycloak/runtime:/runtime
    restart: "no"
`;
}
