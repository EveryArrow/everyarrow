// Tiny integrity fixtures; no real driver/JVM/dependency execution or release.
import { createHash } from "node:crypto";
import fs from "node:fs/promises";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { gzipSync } from "node:zlib";
export const hash = (bytes) => createHash("sha256").update(bytes).digest("hex");

export function fixtureRecords() {
  const files = new Map([
    ["dittoe-runner.jar", Buffer.from("JAR fixture, never executed")],
    ["drivers/mariadb-java-client-3.5.9.jar", Buffer.from("binary fixture")],
    ["drivers/mariadb-java-client-3.5.9-sources.jar", Buffer.from("source fixture")],
    ["drivers/MARIADB-CONNECTOR-J-NOTICE.txt", Buffer.from("LGPL-2.1-or-later; mariadb-java-client-3.5.9-sources.jar")],
    ...["LICENSE", "NOTICE", "LICENSES.md"].map((name) => [`licenses/${name}`, Buffer.from(`fixture ${name}`)]),
    ...["installation-authorization", "utilities", "dittoe-schema", "dittoe-engine", "dittoe-runner"]
      .flatMap((component) => [[`licenses/everyarrow/${component}/LICENSE`, Buffer.from(`fixture terms ${component}`)],
        [`licenses/everyarrow/${component}/bom.json`, Buffer.from('{"bomFormat":"CycloneDX","specVersion":"1.6"}')]]),
  ]);
  const inventory = [...files].map(([name, bytes]) => ({ path: name, sha256: hash(bytes), sizeBytes: bytes.length }))
    .sort((a, b) => a.path < b.path ? -1 : a.path > b.path ? 1 : 0);
  const jar = inventory.find((file) => file.path === "dittoe-runner.jar");
  const manifest = { schemaVersion: 2, component: "dittoe-runner", releaseVersion: "fixture-version",
    artifact: { fileName: jar.path, sha256: jar.sha256, sizeBytes: jar.sizeBytes },
    runtime: { javaMajorVersion: 21, mainClass: "com.everyarrow.dittoe.swarm.runner.DittoeRunner" },
    package: { sha256: hash(inventory.map((file) => `${file.path}\t${file.sha256}\t${file.sizeBytes}\n`).join("")), files: inventory } };
  files.set("dittoe-runner.manifest.json", Buffer.from(JSON.stringify(manifest)));
  files.set("dittoe-runner.jar.sha256", Buffer.from(`${jar.sha256}  dittoe-runner.jar\n`));
  files.set("dittoe-runner.package.sha256", Buffer.from(inventory.map((file) => `${file.sha256}  ${file.path}\n`).join("")));
  return { files, manifest };
}

export async function writeFixture(root, files) {
  for (const [name, bytes] of files) {
    const destination = path.join(root, name);
    await fs.mkdir(path.dirname(destination), { recursive: true });
    await fs.writeFile(destination, bytes);
  }
}

export async function fixtureArchive(root, files) {
  const source = path.join(root, "source");
  await writeFixture(source, files);
  const archive = path.join(root, "fixture.tar.gz");
  const env = { ...process.env };
  delete env.TAR_OPTIONS;
  const result = spawnSync("tar", ["-czf", archive, "-C", source, "."], { env, encoding: "utf8", windowsHide: true });
  if (result.error || result.status !== 0) throw new Error(result.error?.message ?? result.stderr);
  return fs.readFile(archive);
}

export function unsafeArchive(name, type = "0", link = "") {
  // Minimal ustar header used only to feed malformed namespaces/link entries
  // through the real native tar preflight. This is not a product archive parser.
  const header = Buffer.alloc(512);
  const field = (value, offset, length) => header.write(value, offset, length, "ascii");
  field(name, 0, 100);
  field("0000644\0", 100, 8);
  field("0000000\0", 108, 8);
  field("0000000\0", 116, 8);
  field("00000000000\0", 124, 12);
  field("00000000000\0", 136, 12);
  field("        ", 148, 8);
  field(type, 156, 1);
  field(link, 157, 100);
  field("ustar\0", 257, 6);
  field("00", 263, 2);
  const checksum = header.reduce((total, byte) => total + byte, 0);
  field(`${checksum.toString(8).padStart(6, "0")}\0 `, 148, 8);
  return gzipSync(Buffer.concat([header, Buffer.alloc(1024)]));
}
