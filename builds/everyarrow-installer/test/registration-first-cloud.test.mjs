import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import { consoleNginxConfig } from "../lib/console-nginx.mjs";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_SOURCE = path.resolve(TEST_DIR, "../bin/create-everyarrow.mjs");

test("boots cloud installs into registration before hosted Keycloak", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /VITE_REGISTRATION_REQUIRED: cloudMode \? "true" : "false"/);
  assert.match(source, /VITE_REGISTRATION_PATH: "\/ea-registration"/);
  assert.match(source, /VITE_CONSOLE_AUTH_MODE: "oidc"/);
  assert.doesNotMatch(source, /VITE_DEMO_DISABLE_SECURITY/);
  assert.match(source, /cloudKeycloakUrl: "https:\/\/keycloak\.everyarrow\.io\/"/);
  assert.doesNotMatch(source, /cloudMode \? "" : a\.keycloakClientId/);
});

test("keeps the activated platform credential out of browser configuration", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /registration-state:\/var\/lib\/everyarrow-registration/);
  assert.match(source, /EVERYARROW_REGISTRATION_STATE_FILE/);
  assert.match(source, /await persistActivation\(responseBody\)/);
  assert.match(source, /mode: 0o600/);
  assert.match(source, /registered: Boolean\(currentApiKey\(\)\)/);
  assert.doesNotMatch(
    source,
    /VITE_[A-Z0-9_]*PLATFORM_API_KEY/,
  );
});

test("requires registration and bearer authentication for platform calls", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /installation_registration_required/);
  assert.match(source, /bearer_token_required/);
  assert.match(source, /headers\.authorization = bearer/);
  assert.match(source, /headers\["x-everyarrow-api-key"\] = apiKey/);
  const nginx = consoleNginxConfig({ mode: "cloud" });
  assert.match(nginx, /location \^~ \/ea-registration\//);
  assert.match(nginx, /X-Forwarded-Host \$http_host/);
  assert.match(source, /allowedRegistrationOrigins\.has\(parsedOrigin\.origin\)/);
  assert.match(source, /function hasAllowedCsrfOrigin\(req\)/);
  assert.match(source, /Origin prevents browser CSRF/);
  assert.match(source, /installation_claim_required/);
  assert.match(source, /x-everyarrow-installation-claim/);
  assert.match(source, /phase: "CLAIM_PENDING"/);
  assert.match(source, /phase: "VERIFIED"/);
  assert.match(source, /phase: "ACTIVE"/);
  assert.match(source, /RECOVERY_PENDING/);
  assert.match(source, /RECOVERY_VERIFIED/);
  assert.match(source, /installation_already_registered/);
  assert.match(
    source,
    /if \(currentApiKey\(\)\) \{\s+sendJson\(res, 409, \{ error: "installation_already_registered" \}\)/,
  );
  assert.doesNotMatch(source, /function sameOrigin\(req\)/);
});

test("doctor reports an incomplete registration without reading a key from env", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /import net from "node:net"/);
  assert.match(source, /checkRegistrationStatus/);
  assert.match(source, /open the Console to complete registration/);
  assert.doesNotMatch(source, /checkPlatformApiKeyConfigured/);
  assert.doesNotMatch(source, /checkCloudApiKeyAccess/);
});

test("emits a syntactically valid Node proxy", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");
  const functionStart = source.indexOf("function cloudApiKeyProxyScript()");
  const nextFunction = source.indexOf("function consoleRuntimeConfig", functionStart);
  const functionSource =
    functionStart >= 0 && nextFunction > functionStart
      ? source.slice(functionStart, nextFunction).trim()
      : "";

  assert.ok(functionSource, "cloudApiKeyProxyScript should be present");
  const renderProxy = Function(`"use strict"; return (${functionSource});`)();
  const temporaryDirectory = await fs.mkdtemp(path.join(os.tmpdir(), "ea-cloud-proxy-"));
  const proxyPath = path.join(temporaryDirectory, "api-key-proxy.mjs");
  try {
    await fs.writeFile(proxyPath, renderProxy());
    const result = spawnSync(process.execPath, ["--check", proxyPath], {
      encoding: "utf8",
    });
    assert.equal(result.status, 0, result.stderr);
  } finally {
    await fs.rm(temporaryDirectory, { recursive: true, force: true });
  }
});
