import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import { consoleNginxConfig } from "../lib/console-nginx.mjs";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_SOURCE = path.resolve(TEST_DIR, "../bin/create-everyarrow.mjs");

test("provides Foundry the trusted seeded platform console ID", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");
  const platformConsoleId = source.match(
    /const PLATFORM_CONSOLE_ID = "([0-9a-f-]{36})";/,
  )?.[1];

  assert.equal(platformConsoleId, "f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8");
  assert.match(source, /FOUNDRY_CONSOLE_ID=\$\{PLATFORM_CONSOLE_ID\}/);
});

test("proxies generated Foundry routes through the console origin", async () => {
  const source = consoleNginxConfig({ mode: "local" });

  assert.match(source, /location \^~ \/foundry\/generated\//);
  assert.match(source, /location \^~ \/foundry\/generated\/[\s\S]*?proxy_pass http:\/\/event-manager:8080;/);
});

test("does not emit retired DevExtreme runtime configuration", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.doesNotMatch(source, /DEVEXTREME/i);
});

test("proxies only the three impersonation control routes before the SPA fallback", async () => {
  for (const mode of ["local", "cloud"]) {
    const config = consoleNginxConfig({ mode });
    const location = config.match(/location ~ (\^\/security\/impersonation\/[^ ]+) \{([^}]+)\}/);
    assert.ok(location);
    const route = new RegExp(location[1]);
    for (const action of ["start", "status", "end"]) assert.ok(route.test(`/security/impersonation/${action}`));
    for (const path of ["/security/users", "/security/impersonation/status/extra", "/security/impersonation/unknown"]) assert.equal(route.test(path), false);
    assert.ok(location[2].includes(`proxy_pass http://${mode === "cloud" ? "cloud-api-proxy" : "event-manager"}:8080;`));
    assert.ok(config.indexOf(location[0]) < config.indexOf("location / {"));
    assert.doesNotMatch(location[2], /proxy_set_header\s+(Authorization|X-EveryArrow-Authorization)/i);
  }
});
