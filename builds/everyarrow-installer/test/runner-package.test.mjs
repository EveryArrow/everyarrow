import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { installRunnerPackage, parseRunnerManifest, parseRunnerArchiveListing, verifyRunnerDirectory } from "../lib/runner-package.mjs";
import { fixtureRecords, fixtureArchive, writeFixture, hash, unsafeArchive } from "./runner-package-fixture.mjs";

async function temporary(t) {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), "ea-runner-installer-"));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  return root;
}
const manifestBytes = (manifest) => Buffer.from(JSON.stringify(manifest));

test("installs every package file, preserving private config and replacing stale managed drivers", async (t) => {
  const root = await temporary(t);
  const { files, manifest } = fixtureRecords();
  const destination = path.join(root, "runner");
  await fs.mkdir(path.join(destination, "drivers"), { recursive: true });
  await fs.writeFile(path.join(destination, "dittoe-runner.jar"), "legacy JAR");
  await fs.writeFile(path.join(destination, "dittoe-runner.json"), '{"private":"unchanged"}');
  await fs.writeFile(path.join(destination, "drivers", "stale.jar"), "stale");
  const bytes = await fixtureArchive(root, files);
  const result = await installRunnerPackage({ bytes, expectedSha256: hash(bytes), destination });
  assert.equal(result.packageSha256, manifest.package.sha256);
  assert.equal(result.fileCount, 17);
  assert.equal(await fs.readFile(path.join(destination, "dittoe-runner.json"), "utf8"), '{"private":"unchanged"}');
  await assert.rejects(fs.stat(path.join(destination, "drivers", "stale.jar")), { code: "ENOENT" });
  for (const [name, original] of files) assert.deepEqual(await fs.readFile(path.join(destination, name)), original);
  assert.deepEqual((await fs.readdir(root)).filter((name) => name.startsWith(".runner-")), []);
});

test("corrupt wrapper hash leaves the installed package untouched", async (t) => {
  const root = await temporary(t);
  const destination = path.join(root, "runner");
  await fs.mkdir(destination);
  await fs.writeFile(path.join(destination, "dittoe-runner.jar"), "original");
  await assert.rejects(installRunnerPackage({ bytes: Buffer.from("bad"), expectedSha256: "0".repeat(64), destination }), /archive checksum/);
  assert.equal(await fs.readFile(path.join(destination, "dittoe-runner.jar"), "utf8"), "original");
});

for (const [name, change, expected] of [
  ["schema", (m) => { m.schemaVersion = 1; }, /Unsupported/],
  ["traversal", (m) => { m.package.files[0].path = "../escape"; }, /Unsafe/],
  ["absolute", (m) => { m.package.files[0].path = "/escape"; }, /Unsafe/],
  ["duplicate", (m) => { m.package.files[1].path = m.package.files[0].path; }, /Duplicate/],
  ["runtime", (m) => { m.runtime.mainClass = "wrong.Main"; }, /runtime/],
  ["JAR identity", (m) => { m.artifact.sha256 = "0".repeat(64); }, /JAR metadata/],
  ["digest", (m) => { m.package.sha256 = "0".repeat(64); }, /payload digest/],
  ["oversized", (m) => { m.package.files[0].sizeBytes = 2_000_000_000; }, /size limit/],
  ["size type", (m) => { m.package.files[0].sizeBytes = "17"; }, /file size/],
]) test(`rejects manifest ${name}`, () => {
  const { manifest } = fixtureRecords();
  change(manifest);
  assert.throws(() => parseRunnerManifest(manifestBytes(manifest)), expected);
});

for (const [name, mutate, expected] of [
  ["tampered driver", (files) => files.set("drivers/mariadb-java-client-3.5.9.jar", Buffer.from("tampered")), /size conflicts|does not match/],
  ["tampered legal bytes", (files) => files.set("licenses/everyarrow/utilities/LICENSE", Buffer.from("wrong grant")), /size conflicts|does not match/],
  ["extra root file", (files) => files.set(".env", Buffer.from("excluded fixture")), /Unexpected/],
  ["missing source", (files) => files.delete("drivers/mariadb-java-client-3.5.9-sources.jar"), /Missing/],
  ["checksum mismatch", (files) => files.set("dittoe-runner.package.sha256", Buffer.from("wrong")), /checksum file/],
]) test(`rejects ${name} before destination replacement`, async (t) => {
  const root = await temporary(t);
  const { files } = fixtureRecords();
  mutate(files);
  const destination = path.join(root, "runner");
  await fs.mkdir(destination);
  await fs.writeFile(path.join(destination, "dittoe-runner.jar"), "original");
  const bytes = await fixtureArchive(root, files);
  await assert.rejects(installRunnerPackage({ bytes, expectedSha256: hash(bytes), destination }), expected);
  assert.equal(await fs.readFile(path.join(destination, "dittoe-runner.jar"), "utf8"), "original");
  assert.deepEqual((await fs.readdir(root)).filter((name) => name.startsWith(".runner-")), []);
});

test("rejects filesystem links without following their target", async (t) => {
  const root = await temporary(t);
  const { files, manifest } = fixtureRecords();
  await writeFixture(root, files);
  await fs.mkdir(path.join(root, "outside"));
  await fs.symlink(path.join(root, "outside"), path.join(root, "licenses", "linked"), "junction");
  await assert.rejects(verifyRunnerDirectory(root, manifest), /links/);
});

test("archive preflight rejects unsafe paths, duplicate entries, links and oversized data", () => {
  const row = "-rw-r--r--  0 0 0 12 Oct 3 2026 name\n";
  for (const name of ["../escape", "/escape", "C:/escape", "folder\\escape"]) {
    assert.throws(() => parseRunnerArchiveListing(`${name}\n`, row), /Unsafe/);
  }
  assert.throws(() => parseRunnerArchiveListing("same\nsame\n", row + row), /Duplicate/);
  assert.throws(() => parseRunnerArchiveListing("link\n", "lrwxrwxrwx 0 0 0 12 Oct 3 2026 link\n"), /link, special/);
  assert.throws(() => parseRunnerArchiveListing("large\n", row.replace("0 12", "0 2000000000")), /size limit/);
  assert.equal(parseRunnerArchiveListing("file\n", "-rw-r--r-- 0/0 12 2026-10-03 file\n")[0].sizeBytes, 12);
});

test("refuses to remove unmanaged customer files when replacing a package", async (t) => {
  const root = await temporary(t);
  const { files } = fixtureRecords();
  const destination = path.join(root, "runner");
  await fs.mkdir(destination);
  await fs.writeFile(path.join(destination, "customer-notes.txt"), "preserve me");
  const bytes = await fixtureArchive(root, files);
  await assert.rejects(installRunnerPackage({ bytes, expectedSha256: hash(bytes), destination }), /unmanaged/);
  assert.equal(await fs.readFile(path.join(destination, "customer-notes.txt"), "utf8"), "preserve me");
});

for (const [name, type, link, expected] of [
  ["../outside", "0", "", /Unsafe/],
  ["/outside", "0", "", /Unsafe/],
  ["link", "2", "../outside", /link, special/],
  ["hardlink", "1", "../outside", /link, special/],
  ["pipe", "6", "", /link, special/],
]) test(`native preflight rejects unsafe tar member ${name}/${type}`, async (t) => {
  const root = await temporary(t);
  const bytes = unsafeArchive(name, type, link);
  await assert.rejects(installRunnerPackage({ bytes, expectedSha256: hash(bytes), destination: path.join(root, "runner") }), expected);
  await assert.rejects(fs.stat(path.join(root, "runner")), { code: "ENOENT" });
  await assert.rejects(fs.stat(path.join(root, "outside")), { code: "ENOENT" });
});

test("generated Compose mounts the full verified package and keeps identity separate", async () => {
  const source = (await fs.readFile(new URL("../bin/create-everyarrow.mjs", import.meta.url), "utf8")).replaceAll("\r\n", "\n");
  const start = source.indexOf("function dockerRunnerService(");
  const end = source.indexOf("\nfunction ", start + 1);
  const render = Function("PLATFORM_IMAGES", "runnerDeploymentShutdownAllowanceSeconds",
    `${source.slice(start, end)}; return dockerRunnerService;`)({ java: "fixture-java" }, () => 60);
  const compose = render({ dockerRunner: true });
  assert.match(compose, /\.\/docker\/runner:\/workspace\/\.runner:ro/);
  assert.doesNotMatch(compose, /\.\/docker\/runner\/dittoe-runner\.jar:/);
  assert.match(compose, /sha256sum --check dittoe-runner\.package\.sha256 &&/);
  assert.match(compose, /dittoe-runner-identity:\/var\/lib\/everyarrow\/identity/);
});
