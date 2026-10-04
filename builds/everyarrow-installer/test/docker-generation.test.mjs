import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import test from "node:test";

const source = (await fs.readFile(new URL("../bin/create-everyarrow.mjs", import.meta.url), "utf8")).replaceAll("\r\n", "\n");
const start = source.indexOf("async function writeProject(");
const end = source.indexOf("\nfunction renderProjectFiles(", start);
assert.ok(start >= 0 && end > start);

test("deployment generation writes inputs without executing a host build", async () => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), "everyarrow-docker-generation-"));
  const calls = [];
  const record = (name) => async () => { calls.push(name); };
  const dependencies = {
    fs, path, process, PACKAGE_ROOT: root,
    renderProjectFiles: () => [{ path: "docker-compose.yml", content: "services: {}\n" }],
    copyRuntimeImageContexts: record("runtime-contexts"),
    copyKeycloakImageContext: record("keycloak-context"),
    downloadConsoleBundle: record("console"),
    copyPostgresSeedSql: record("platform-sql"),
    copyAdventureWorksSeed: record("demo-data"),
    downloadPluginJars: record("plugins"),
    copyLocalRunnerArtifacts: record("runner"),
    buildEveryArrowHost: () => { throw new Error("Host builds are forbidden"); },
    spawnSync: () => { throw new Error("Host process execution is forbidden"); },
  };
  const write = Function(...Object.keys(dependencies), `${source.slice(start, end)}; return writeProject;`)(...Object.values(dependencies));
  try {
    await write(root, {
      mode: "local", workspaceDir: "workspace", dockerRunner: true,
      everyarrowContext: path.join(root, "no-maven-or-java"), seedSqlDir: "",
      releaseChannel: "prod", skipHostBuild: false,
    }, false);
    assert.deepEqual(calls, ["runtime-contexts", "keycloak-context", "console", "platform-sql", "demo-data", "plugins", "runner"]);
    assert.equal(await fs.readFile(path.join(root, "docker-compose.yml"), "utf8"), "services: {}\n");
    assert.equal(JSON.parse(await fs.readFile(path.join(root, "docker/artifact-manifest.json"), "utf8")).releaseChannel, "prod");
  } finally {
    await fs.rm(root, { recursive: true, force: true });
  }
});
