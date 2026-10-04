import assert from "node:assert/strict";
import fs from "node:fs/promises";
import test from "node:test";
const source = (await fs.readFile(new URL("../bin/create-everyarrow.mjs", import.meta.url), "utf8")).replaceAll("\r\n", "\n");
function definition(name) {
  const start = source.indexOf(`function ${name}(`);
  const end = source.indexOf("\nfunction ", start + 1);
  assert.ok(start >= 0 && end > start);
  return source.slice(start, end);
}
test("worker state is private persistent runtime input and survives generated-container replacement", () => {
  const render = Function("PLATFORM_IMAGES", "runnerDeploymentShutdownAllowanceSeconds", `${definition("dockerRunnerService")}; return dockerRunnerService;`)({ java: "test-java" }, () => 60);
  const a = render({ dockerRunner: true });
  assert.match(a, /EA_INSTALLATION_STATE_DIRECTORY: \/var\/lib\/everyarrow\/identity/);
  assert.match(a, /dittoe-runner-identity:\/var\/lib\/everyarrow\/identity/);
  assert.match(a, /installation-identity-permissions:[\s\S]*service_completed_successfully/);
  assert.doesNotMatch(a, /privateKey|authorizationToken|EA_EXECUTION_LICENSE_PUBLIC_KEY/);
  assert.equal(render({ dockerRunner: false }), "");
  assert.equal(a, render({ dockerRunner: true }), "rerender must not create a new identity");
});
test("Event Manager and workers do not share authorization storage", () => {
  assert.match(source, /event-manager-identity:\/var\/lib\/everyarrow\/identity/);
  assert.match(source, /dittoe-runner-identity:\/var\/lib\/everyarrow\/identity/);
  assert.match(source, /event-manager-identity:\n  dittoe-runner-identity:/);
  assert.match(source, /chmod 700 \/identity\/event-manager \/identity\/dittoe-runner/);
});
