import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_SOURCE = path.resolve(TEST_DIR, "../bin/create-everyarrow.mjs");

test("generates secrets instead of shipping known bootstrap credentials", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.doesNotMatch(source, /ChangeMe123!/);
  assert.doesNotMatch(source, /keycloakAdminPassword: "admin"/);
  assert.doesNotMatch(source, /platformApiKey: "ea_platform_change-me"/);
  assert.match(
    source,
    /process\.env\.EVERYARROW_OWNER_PASSWORD[\s\S]+randomBytes\(32\)\.toString\("base64url"\)/,
  );
  assert.match(
    source,
    /process\.env\.KEYCLOAK_ADMIN_PASSWORD[\s\S]+randomBytes\(32\)\.toString\("base64url"\)/,
  );
  assert.match(
    source,
    /process\.env\.KEYCLOAK_DB_PASSWORD[\s\S]+randomBytes\(32\)\.toString\("base64url"\)/,
  );
  assert.match(
    source,
    /process\.env\.EVERYARROW_REGISTRATION_CLAIM_SECRET[\s\S]+randomBytes\(32\)\.toString\("base64url"\)/,
  );
  assert.match(source, /EVERYARROW_OWNER_PASSWORD=/);
  assert.match(source, /EVERYARROW_OWNER_API_KEY=/);
  assert.doesNotMatch(source, /^EVERYARROW_ADMIN_PASSWORD=/m);
  assert.doesNotMatch(source, /^EVERYARROW_ADMIN_API_KEY=/m);
});

test("publishes customer-facing local services on loopback only", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /127\.0\.0\.1:\\\$\{POSTGRES_PORT\}:5432/);
  assert.match(source, /127\.0\.0\.1:\\\$\{EVENT_MANAGER_PORT\}:8080/);
  assert.match(source, /127\.0\.0\.1:\\\$\{CONSOLE_PORT\}:80/);
});
