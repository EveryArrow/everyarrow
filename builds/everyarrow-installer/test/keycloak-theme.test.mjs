import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import {
  KEYCLOAK_BASE_IMAGE,
  KEYCLOAK_THEME_NAME,
  copyKeycloakImageContext,
  keycloakComposeServices,
  keycloakRealmThemeScript,
} from "../lib/keycloak-theme.mjs";

test("copies a versioned EveryArrow theme into the generated Keycloak image context", async (t) => {
  const targetDir = await fs.mkdtemp(path.join(os.tmpdir(), "everyarrow-keycloak-theme-"));
  t.after(() => fs.rm(targetDir, { recursive: true, force: true }));

  await fs.mkdir(path.join(targetDir, "docker", "keycloak"), { recursive: true });
  await copyKeycloakImageContext(targetDir);

  const keycloakDir = path.join(targetDir, "docker", "keycloak");
  const themeDir = path.join(keycloakDir, "themes", KEYCLOAK_THEME_NAME, "login");
  const [containerfile, themeProperties, css, messages, logo] = await Promise.all([
    fs.readFile(path.join(keycloakDir, "Containerfile"), "utf8"),
    fs.readFile(path.join(themeDir, "theme.properties"), "utf8"),
    fs.readFile(path.join(themeDir, "resources", "css", "everyarrow.css"), "utf8"),
    fs.readFile(path.join(themeDir, "messages", "messages_en.properties"), "utf8"),
    fs.readFile(path.join(themeDir, "resources", "img", "everyarrow-mark.svg"), "utf8"),
  ]);

  assert.match(
    containerfile,
    new RegExp(`ARG KEYCLOAK_BASE_IMAGE=${escapeRegex(KEYCLOAK_BASE_IMAGE)}`),
  );
  assert.match(containerfile, /FROM \$\{KEYCLOAK_BASE_IMAGE\} AS builder/);
  assert.match(containerfile, /RUN \/opt\/keycloak\/bin\/kc\.sh build/);
  assert.match(containerfile, /COPY --from=builder --chown=keycloak:keycloak/);
  assert.match(containerfile, /COPY --chown=keycloak:keycloak themes\/everyarrow/);
  assert.match(containerfile, /USER 1000/);
  assert.match(themeProperties, /^parent=keycloak\.v2$/m);
  assert.match(themeProperties, /^styles=css\/everyarrow\.css$/m);
  assert.match(css, /#kc-header-wrapper::before/);
  assert.match(css, /@media \(max-width: 480px\)/);
  assert.match(css, /:focus-visible/);
  assert.match(css, /prefers-reduced-motion/);
  assert.match(messages, /^invalidUsernameOrPasswordMessage=/m);
  assert.match(messages, /^expiredActionMessage=/m);
  assert.match(messages, /^loginTotpTitle=/m);
  assert.match(logo, /<title>EveryArrow<\/title>/);

  const themeFiles = await listFiles(themeDir);
  assert.equal(
    themeFiles.some((file) => file.endsWith(".ftl")),
    false,
    "the theme should inherit Keycloak templates to preserve all authentication states",
  );
});

test("produces idempotent realm settings for the branded login theme", () => {
  const script = keycloakRealmThemeScript();

  assert.match(script, /\$KC update realms\/"\$REALM"/);
  assert.match(script, /-s displayName=EveryArrow/);
  assert.match(script, /-s displayNameHtml=EveryArrow/);
  assert.match(script, /-s loginTheme="\$LOGIN_THEME"/);
});

test("builds Keycloak from the generated theme context and applies it during bootstrap", () => {
  const compose = keycloakComposeServices();

  assert.match(compose, /image: everyarrow-keycloak:local/);
  assert.match(
    compose,
    /keycloak:\s+image: everyarrow-keycloak:local\s+pull_policy: build/,
  );
  assert.match(compose, /context: \.\/docker\/keycloak/);
  assert.match(compose, /dockerfile: Containerfile/);
  assert.match(compose, new RegExp(`KEYCLOAK_BASE_IMAGE: ${escapeRegex(KEYCLOAK_BASE_IMAGE)}`));
  assert.match(
    compose,
    /keycloak-bootstrap:\s+image: everyarrow-keycloak:local\s+pull_policy: never/,
  );
  assert.match(compose, /command: \["start", "--optimized"\]/);
  assert.doesNotMatch(compose, /start-dev/);
  assert.match(
    compose,
    /keycloak-postgres:\s+image: everyarrow-postgres:local\s+pull_policy: build/,
  );
  assert.match(compose, /context: \.\/docker\/postgres/);
  assert.match(compose, /KC_DB_URL: jdbc:postgresql:\/\/keycloak-postgres:5432\/keycloak/);
  assert.match(compose, /KC_DB_PASSWORD: \$\{KEYCLOAK_DB_PASSWORD\}/);
  assert.match(compose, /KC_HOSTNAME: http:\/\/localhost:\$\{KEYCLOAK_PORT\}/);
  assert.match(compose, /KC_HOSTNAME_STRICT: "true"/);
  assert.match(compose, /identity-internal/);
  assert.match(compose, /127\.0\.0\.1\/9000/);
  assert.match(compose, /no-new-privileges:true/);
  assert.match(compose, /cap_drop:\s+- ALL/);
  assert.match(compose, /KEYCLOAK_LOGIN_THEME: \$\{KEYCLOAK_LOGIN_THEME\}/);
  assert.match(compose, /EVERYARROW_OWNER_EMAIL: \$\{EVERYARROW_OWNER_EMAIL\}/);
  assert.match(compose, /EVERYARROW_OWNER_PASSWORD: \$\{EVERYARROW_OWNER_PASSWORD\}/);
  assert.match(compose, /keycloak:\s+condition: service_healthy/);
  assert.match(compose, /127\.0\.0\.1:\$\{KEYCLOAK_PORT\}:8080/);
  assert.doesNotMatch(compose, /keycloak-data:\/opt\/keycloak\/data/);
  assert.match(
    compose,
    /keycloak-postgres:[\s\S]*?restart: always[\s\S]*?keycloak:[\s\S]*?restart: always[\s\S]*?keycloak-bootstrap:/,
  );
  assert.match(compose, /keycloak-bootstrap:[\s\S]*?restart: "no"/);
});

function escapeRegex(value) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

async function listFiles(directory) {
  const entries = await fs.readdir(directory, { withFileTypes: true });
  const files = [];

  for (const entry of entries) {
    const entryPath = path.join(directory, entry.name);
    if (entry.isDirectory()) {
      files.push(...await listFiles(entryPath));
    } else {
      files.push(entryPath);
    }
  }

  return files;
}
