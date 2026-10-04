import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_SOURCE = path.resolve(TEST_DIR, "../bin/create-everyarrow.mjs");

test("uses a one-shot Keycloak bootstrap administrator", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /BOOTSTRAP_MARKER=\/runtime\/keycloak-bootstrap-complete/);
  assert.match(source, /realm_is_available\(\)/);
  assert.match(source, /GET \/realms\/%s\/\.well-known\/openid-configuration/);
  assert.match(source, /Discarding stale Keycloak bootstrap state/);
  assert.match(source, /rm -f "\$BOOTSTRAP_MARKER" "\$OWNER_SUBJECT_FILE"/);
  assert.match(source, /\$KC delete users\/"\$BOOTSTRAP_ADMIN_ID" -r master/);
  assert.match(source, /"complete" > "\$BOOTSTRAP_MARKER"/);
  assert.match(source, /Temporary Keycloak bootstrap administrator was not found/);
});

test("provisions the installation owner with configurable first-login MFA", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /EVERYARROW_OWNER_EMAIL/);
  assert.match(source, /EVERYARROW_OWNER_PASSWORD/);
  assert.match(source, /\/runtime\/owner-subject/);
  assert.match(source, /REQUIRED_ACTIONS='\["UPDATE_PASSWORD","CONFIGURE_TOTP"\]'/);
  assert.match(source, /REQUIRED_ACTIONS='\["UPDATE_PASSWORD"\]'/);
  assert.match(source, /EVERYARROW_ENABLE_MFA/);
  assert.match(source, /--temporary=true/);
  assert.match(source, /authentication\/required-actions\/CONFIGURE_TOTP/);
  assert.match(source, /-s defaultAction=true/);
  assert.match(source, /-s defaultAction=false/);
  assert.doesNotMatch(source, /--temporary=false/);
});

test("disables non-browser grants for the public Console client", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /-s standardFlowEnabled=true/);
  assert.match(source, /-s directAccessGrantsEnabled=false/);
  assert.match(source, /-s implicitFlowEnabled=false/);
  assert.match(source, /-s serviceAccountsEnabled=false/);
  assert.doesNotMatch(source, /-s directAccessGrantsEnabled=true/);
});
