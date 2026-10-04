import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import fs from "node:fs/promises";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_SOURCE = path.resolve(TEST_DIR, "../bin/create-everyarrow.mjs");
const CLAIM_SECRET = "test-installation-claim-secret-0123456789abcdef";
const ORIGIN = "http://localhost:3000";

test("binds claim and recovery activation to persisted state and possession", async (t) => {
  const temporaryDirectory = await fs.mkdtemp(
    path.join(os.tmpdir(), "ea-registration-state-"),
  );
  t.after(() => fs.rm(temporaryDirectory, { recursive: true, force: true }));

  const proxyPath = path.join(temporaryDirectory, "api-key-proxy.mjs");
  const statePath = path.join(temporaryDirectory, "state.json");
  await fs.writeFile(proxyPath, await renderProxy(), { mode: 0o600 });

  const upstreamRequests = [];
  const upstream = http.createServer(async (request, response) => {
    const requestBody = await readJsonBody(request);
    upstreamRequests.push({
      path: request.url,
      claimForwarded: Boolean(request.headers["x-everyarrow-installation-claim"]),
      apiKey: request.headers["x-everyarrow-api-key"] || "",
      bearer: request.headers.authorization || "",
      body: requestBody,
    });

    const responses = {
      "/ea-registration/start": {
        registrationId: "claim-1",
        deliveryChannel: "email",
        destinationHint: "a***@example.com",
        expiresInSeconds: 300,
      },
      "/ea-registration/verify": {
        verified: true,
        activationKey: "claim-activation-key",
        expiresInSeconds: 300,
      },
      "/ea-registration/activate": {
        platformApiKey: "ea_platform_initial",
        installation: {
          installationId: "installation-1",
          customerNumber: "customer-1",
          customerName: "Initial owner",
        },
      },
      "/ea-registration/recovery/start": {
        registrationId: "recovery-1",
        deliveryChannel: "sms",
        destinationHint: "***-***-0100",
        expiresInSeconds: 300,
      },
      "/ea-registration/recovery/verify": {
        verified: true,
        activationKey: "recovery-activation-key",
        expiresInSeconds: 300,
      },
      "/ea-registration/recovery/activate": {
        platformApiKey: "ea_platform_recovered",
        installation: {
          installationId: "installation-1",
          customerNumber: "customer-1",
          customerName: "Recovered owner",
        },
      },
    };
    const body = responses[request.url];
    response.writeHead(body ? 200 : 404, {
      "content-type": "application/json",
    });
    response.end(JSON.stringify(body || { error: "not_found" }));
  });
  await listen(upstream);
  t.after(() => close(upstream));

  const proxyPort = await reservePort();
  const upstreamPort = upstream.address().port;
  const child = spawn(process.execPath, [proxyPath], {
    env: {
      ...process.env,
      EVERYARROW_CLOUD_BACKEND_URI: `http://127.0.0.1:${upstreamPort}`,
      EVERYARROW_CLOUD_PROXY_PORT: String(proxyPort),
      EVERYARROW_REGISTRATION_STATE_FILE: statePath,
      EVERYARROW_REGISTRATION_ALLOWED_ORIGINS: ORIGIN,
      EVERYARROW_REGISTRATION_CLAIM_SECRET: CLAIM_SECRET,
      EVERYARROW_PLATFORM_API_KEY: "",
    },
    stdio: ["ignore", "pipe", "pipe"],
  });
  let childOutput = "";
  child.stdout.on("data", (data) => {
    childOutput += data.toString();
  });
  child.stderr.on("data", (data) => {
    childOutput += data.toString();
  });
  t.after(() => stopChild(child));
  await waitUntilReady(proxyPort, child, () => childOutput);

  const forgedActivation = await request(proxyPort, "/ea-registration/activate", {
    registrationId: "claim-1",
    activationKey: "attacker-controlled",
  });
  assert.equal(forgedActivation.status, 403);
  assert.equal(forgedActivation.body.error, "installation_claim_required");
  assert.equal(upstreamRequests.length, 0);

  const skippedActivation = await request(
    proxyPort,
    "/ea-registration/activate",
    { registrationId: "claim-1", activationKey: "claim-activation-key" },
    { claim: true },
  );
  assert.equal(skippedActivation.status, 409);
  assert.equal(skippedActivation.body.error, "registration_state_conflict");
  assert.equal(upstreamRequests.length, 0);

  const started = await request(
    proxyPort,
    "/ea-registration/start",
    { email: "owner@example.com" },
    { claim: true },
  );
  assert.equal(started.status, 200);
  assert.equal(started.body.registrationId, "claim-1");
  assert.equal((await readState(statePath)).phase, "CLAIM_PENDING");

  const wrongRegistration = await request(
    proxyPort,
    "/ea-registration/verify",
    { registrationId: "wrong", code: "123456" },
    { claim: true },
  );
  assert.equal(wrongRegistration.status, 409);

  const verified = await request(
    proxyPort,
    "/ea-registration/verify",
    { registrationId: "claim-1", code: "123456" },
    { claim: true },
  );
  assert.equal(verified.status, 200);
  assert.equal(verified.body.verified, true);
  const verifiedState = await readState(statePath);
  assert.equal(verifiedState.phase, "VERIFIED");
  assert.equal("activationKey" in verifiedState, false);
  assert.equal("activationKeyHash" in verifiedState, false);
  assert.match(verifiedState.protectedActivationKey.ciphertext, /^[A-Za-z0-9+/=]+$/);
  assert.match(verifiedState.protectedActivationKey.iv, /^[A-Za-z0-9+/=]+$/);
  assert.match(verifiedState.protectedActivationKey.authTag, /^[A-Za-z0-9+/=]+$/);

  const activationRequests = [
    request(
      proxyPort,
      "/ea-registration/activate",
      { registrationId: "claim-1" },
      { claim: true },
    ),
    request(
      proxyPort,
      "/ea-registration/activate",
      { registrationId: "claim-1" },
      { claim: true },
    ),
  ];
  const activationResponses = await Promise.all(activationRequests);
  assert.deepEqual(
    activationResponses.map((response) => response.status).sort(),
    [200, 409],
  );
  assert.equal((await readState(statePath)).platformApiKey, "ea_platform_initial");

  const repeatActivation = await request(
    proxyPort,
    "/ea-registration/activate",
    { registrationId: "claim-1" },
    { claim: true },
  );
  assert.equal(repeatActivation.status, 409);
  assert.equal(repeatActivation.body.error, "installation_already_registered");

  const unauthenticatedRecovery = await request(
    proxyPort,
    "/ea-registration/recovery/start",
    { channel: "sms" },
    { claim: true },
  );
  assert.equal(unauthenticatedRecovery.status, 401);

  const recoveryOptions = { claim: true, bearer: "Bearer owner-token" };
  const recoveryStarted = await request(
    proxyPort,
    "/ea-registration/recovery/start",
    { channel: "sms" },
    recoveryOptions,
  );
  assert.equal(recoveryStarted.status, 200);

  const recoveryVerified = await request(
    proxyPort,
    "/ea-registration/recovery/verify",
    { registrationId: "recovery-1", code: "654321" },
    recoveryOptions,
  );
  assert.equal(recoveryVerified.status, 200);
  assert.equal(recoveryVerified.body.verified, true);

  const recoveryActivated = await request(
    proxyPort,
    "/ea-registration/recovery/activate",
    { registrationId: "recovery-1" },
    recoveryOptions,
  );
  assert.equal(recoveryActivated.status, 200);
  assert.equal(recoveryActivated.body.recovered, true);

  const recoveredState = await readState(statePath);
  assert.equal(recoveredState.phase, "ACTIVE");
  assert.equal(recoveredState.platformApiKey, "ea_platform_recovered");
  assert.equal(recoveredState.installation.customerName, "Recovered owner");
  assert.equal(upstreamRequests.some((entry) => entry.claimForwarded), false);
  assert.equal(
    upstreamRequests.find((entry) => entry.path === "/ea-registration/activate")
      ?.body.activationKey,
    "claim-activation-key",
  );

  const recoveryUpstream = upstreamRequests.filter((entry) =>
    entry.path.startsWith("/ea-registration/recovery/"));
  assert.equal(recoveryUpstream.length, 3);
  for (const entry of recoveryUpstream) {
    assert.equal(entry.apiKey, "ea_platform_initial");
    assert.equal(entry.bearer, "Bearer owner-token");
  }
  assert.equal(
    recoveryUpstream.find((entry) => entry.path.endsWith("/activate"))
      ?.body.activationKey,
    "recovery-activation-key",
  );
});

async function renderProxy() {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");
  const functionStart = source.indexOf("function cloudApiKeyProxyScript()");
  const nextFunction = source.indexOf("function consoleRuntimeConfig", functionStart);
  assert.ok(functionStart >= 0 && nextFunction > functionStart);
  const render = Function(
    `"use strict"; return (${source.slice(functionStart, nextFunction).trim()});`,
  )();
  return render();
}

function request(port, requestPath, body, options = {}) {
  const encodedBody = JSON.stringify(body);
  return new Promise((resolve, reject) => {
    const headers = {
      "content-type": "application/json",
      "content-length": Buffer.byteLength(encodedBody),
      host: "localhost:3000",
      origin: ORIGIN,
    };
    if (options.claim) {
      headers["x-everyarrow-installation-claim"] = CLAIM_SECRET;
    }
    if (options.bearer) {
      headers.authorization = options.bearer;
    }
    const outgoing = http.request({
      host: "127.0.0.1",
      port,
      path: requestPath,
      method: "POST",
      headers,
    }, (response) => {
      let responseBody = "";
      response.setEncoding("utf8");
      response.on("data", (chunk) => {
        responseBody += chunk;
      });
      response.on("end", () => resolve({
        status: response.statusCode,
        body: JSON.parse(responseBody),
      }));
    });
    outgoing.once("error", reject);
    outgoing.end(encodedBody);
  });
}

async function waitUntilReady(port, child, output) {
  for (let attempt = 0; attempt < 50; attempt += 1) {
    if (child.exitCode !== null) {
      throw new Error(`Generated proxy exited early: ${output()}`);
    }
    try {
      const response = await fetch(
        `http://127.0.0.1:${port}/ea-registration/status`,
      );
      if (response.ok) {
        return;
      }
    } catch {
      // Proxy startup is still in progress.
    }
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
  throw new Error(`Generated proxy did not start: ${output()}`);
}

function listen(server) {
  return new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(0, "127.0.0.1", resolve);
  });
}

async function reservePort() {
  const server = http.createServer();
  await listen(server);
  const port = server.address().port;
  await close(server);
  return port;
}

function close(server) {
  return new Promise((resolve) => server.close(resolve));
}

function stopChild(child) {
  if (child.exitCode !== null) {
    return;
  }
  child.kill();
}

async function readState(statePath) {
  return JSON.parse(await fs.readFile(statePath, "utf8"));
}

function readJsonBody(request) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    request.on("data", (chunk) => chunks.push(chunk));
    request.once("error", reject);
    request.on("end", () => {
      const body = Buffer.concat(chunks).toString("utf8");
      resolve(body ? JSON.parse(body) : {});
    });
  });
}
