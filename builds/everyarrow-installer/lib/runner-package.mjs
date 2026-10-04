// Consumer of the existing schema-2 Runner artifact contract; never runs Java.
import { createHash, randomUUID } from "node:crypto";
import { createReadStream } from "node:fs";
import fs from "node:fs/promises";
import path from "node:path";
import { spawnSync } from "node:child_process";

export const RUNNER_PACKAGE_ASSET = "dittoe-runner.package.tar.gz";
export const MAX_RUNNER_PACKAGE_BYTES = 1_200_000_000;
const MAX_METADATA_BYTES = 16 * 1024 * 1024;
const MAX_PACKAGE_FILES = 20_000;
const CONTROL_FILES = ["dittoe-runner.manifest.json", "dittoe-runner.jar.sha256", "dittoe-runner.package.sha256"];
const LEGAL_COMPONENTS = ["installation-authorization", "utilities", "dittoe-schema", "dittoe-engine", "dittoe-runner"];
const MAIN_CLASS = "com.everyarrow.dittoe.swarm.runner.DittoeRunner";
const hash = (bytes) => createHash("sha256").update(bytes).digest("hex");
const require = (condition, message) => { if (!condition) throw new Error(message); };

function safePath(value) {
  require(typeof value === "string" && value.length > 0 && value.length <= 1024,
    "Invalid Runner package path");
  require(!/[\\:\x00-\x1f*?"<>|]/.test(value) && !value.startsWith("/"), "Unsafe Runner package path");
  require(value.split("/").every((part) => part && part !== "." && part !== ".."
    && !/[. ]$/.test(part) && !/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(part)),
  "Unsafe Runner package path");
  return value;
}

function payloadPath(value) {
  safePath(value);
  require(value === "dittoe-runner.jar" || /^drivers\/[^/]+$/.test(value)
    || /^licenses\/(LICENSE|NOTICE|LICENSES\.md)$/.test(value)
    || LEGAL_COMPONENTS.some((name) => value.startsWith(`licenses/everyarrow/${name}/`)),
  "Unexpected Runner package payload path");
  return value;
}

async function removeOwnedDirectory(parent, directory, prefix) {
  const absolute = path.resolve(directory);
  require(path.dirname(absolute) === path.resolve(parent) && path.basename(absolute).startsWith(prefix),
    "Unsafe Runner temporary cleanup path");
  await realDirectory(absolute);
  await fs.rm(absolute, { recursive: true, force: true });
}

export function parseRunnerManifest(bytes) {
  require(bytes.length <= MAX_METADATA_BYTES, "Runner manifest exceeds the size limit");
  let manifest;
  try { manifest = JSON.parse(bytes.toString("utf8")); } catch { throw new Error("Invalid Runner manifest JSON"); }
  require(manifest?.schemaVersion === 2 && manifest.component === "dittoe-runner",
    "Unsupported Runner package contract; regenerate the canonical package");
  require(typeof manifest.releaseVersion === "string" && manifest.releaseVersion.trim(), "Missing Runner release version");
  require(manifest.runtime?.javaMajorVersion === 21 && manifest.runtime.mainClass === MAIN_CLASS,
    "Invalid Runner runtime contract");
  const files = manifest.package?.files;
  require(Array.isArray(files) && files.length > 0 && files.length <= MAX_PACKAGE_FILES, "Invalid Runner file inventory");
  const paths = new Set();
  let previous = "";
  let total = 0;
  for (const file of files) {
    require(file && typeof file === "object", "Invalid Runner file record");
    payloadPath(file.path);
    require(!paths.has(file.path.toLowerCase()) && file.path > previous, "Duplicate or unsorted Runner inventory path");
    paths.add(file.path.toLowerCase());
    previous = file.path;
    require(typeof file.sha256 === "string" && /^[a-f0-9]{64}$/.test(file.sha256), "Invalid Runner file digest");
    require(Number.isSafeInteger(file.sizeBytes) && file.sizeBytes >= 0, "Invalid Runner file size");
    total += file.sizeBytes;
    require(total <= MAX_RUNNER_PACKAGE_BYTES, "Runner payload exceeds the size limit");
  }
  const exactPaths = new Set(files.map((file) => file.path));
  for (const name of ["dittoe-runner.jar", "licenses/LICENSE", "licenses/NOTICE", "licenses/LICENSES.md",
    ...LEGAL_COMPONENTS.flatMap((component) => ["LICENSE", "bom.json"].map((name) => `licenses/everyarrow/${component}/${name}`))]) {
    require(exactPaths.has(name), `Missing Runner package input: ${name}`);
  }
  const driverFiles = files.filter((file) => file.path.startsWith("drivers/"));
  const binaries = driverFiles.filter((file) => /^drivers\/mariadb-java-client-[0-9.]+\.jar$/.test(file.path));
  require(driverFiles.length === 3 && binaries.length === 1, "Runner requires one driver, matching source and notice");
  require(exactPaths.has(binaries[0].path.replace(/\.jar$/, "-sources.jar"))
    && exactPaths.has("drivers/MARIADB-CONNECTOR-J-NOTICE.txt"), "Missing matching Runner driver source or notice");
  const jar = files.find((file) => file.path === "dittoe-runner.jar");
  require(manifest.artifact?.fileName === "dittoe-runner.jar" && manifest.artifact.sha256 === jar.sha256
    && manifest.artifact.sizeBytes === jar.sizeBytes, "Runner JAR metadata conflicts with its inventory");
  const digest = hash(files.map((file) => `${file.path}\t${file.sha256}\t${file.sizeBytes}\n`).join(""));
  require(manifest.package.sha256 === digest, "Runner payload digest conflicts with its inventory");
  return manifest;
}

function runTar(args, maximumOutput = MAX_METADATA_BYTES) {
  const env = { ...process.env, LC_ALL: "C", TZ: "UTC" };
  delete env.TAR_OPTIONS;
  const result = spawnSync("tar", args, { encoding: "utf8", env, maxBuffer: maximumOutput, timeout: 30_000,
    windowsHide: true });
  require(!result.error && result.status === 0, `Runner archive inspection/extraction failed: ${result.error?.message ?? "tar returned an error"}`);
  return result.stdout;
}

export function parseRunnerArchiveListing(namesText, detailsText) {
  const lines = (text) => text.replace(/\r\n/g, "\n").replace(/\n$/, "").split("\n");
  const names = lines(namesText);
  const details = lines(detailsText);
  require(names.length === details.length && names.length <= MAX_PACKAGE_FILES * 2, "Invalid Runner archive listing");
  const seen = new Set();
  return names.map((name, index) => {
    // GNU tar and bsdtar document ls-style -tv listings. Numeric-owner forms
    // differ; accept only their regular file/directory rows and bounded sizes.
    const record = details[index].match(/^([d-])[rwxStTs-]{9}[+@]?\s+(?:\d+\/\d+\s+(\d+)|\d+\s+\d+\s+\d+\s+(\d+))\s/);
    require(record, "Runner archive contains a link, special entry or unsupported listing");
    const sizeBytes = Number(record[2] ?? record[3]);
    require(Number.isSafeInteger(sizeBytes) && sizeBytes >= 0 && sizeBytes <= MAX_RUNNER_PACKAGE_BYTES,
      "Runner archive entry exceeds the size limit");
    let relative = name.replace(/^\.\//, "").replace(/\/$/, "");
    if (relative === ".") relative = "";
    if (relative && relative !== ".") safePath(relative);
    else require(record[1] === "d", "Invalid Runner archive root entry");
    require(!seen.has(relative.toLowerCase()), "Duplicate Runner archive path");
    seen.add(relative.toLowerCase());
    return { path: relative, rawName: name, directory: record[1] === "d", sizeBytes };
  });
}

function validateArchiveInventory(entries, manifest) {
  const expectedFiles = new Map(manifest.package.files.map((file) => [file.path, file.sizeBytes]));
  const expectedDirectories = new Set([""]);
  for (const name of [...expectedFiles.keys(), ...CONTROL_FILES]) {
    const parts = name.split("/");
    for (let end = 1; end < parts.length; end++) expectedDirectories.add(parts.slice(0, end).join("/"));
  }
  const present = new Set();
  for (const entry of entries) {
    if (entry.directory) {
      require(expectedDirectories.has(entry.path), "Unexpected Runner archive directory");
    } else {
      require(expectedFiles.has(entry.path) || CONTROL_FILES.includes(entry.path), "Unexpected Runner archive file");
      require(expectedFiles.has(entry.path) ? entry.sizeBytes === expectedFiles.get(entry.path)
        : entry.sizeBytes <= MAX_METADATA_BYTES, "Runner archive size conflicts with its manifest");
      present.add(entry.path);
    }
  }
  require(present.size === expectedFiles.size + CONTROL_FILES.length
    && [...expectedFiles.keys(), ...CONTROL_FILES].every((name) => present.has(name)), "Missing Runner archive input");
}

async function realDirectory(root) {
  const info = await fs.lstat(root);
  require(info.isDirectory() && !info.isSymbolicLink(), "Runner directory may not be a link or special entry");
}

async function fileInventory(root, relative = "", result = new Map()) {
  await realDirectory(path.join(root, relative));
  for (const name of await fs.readdir(path.join(root, relative))) {
    const member = relative ? `${relative}/${name}` : name;
    safePath(member);
    const info = await fs.lstat(path.join(root, member));
    require(!info.isSymbolicLink(), "Runner package may not contain links");
    if (info.isDirectory()) await fileInventory(root, member, result);
    else {
      require(info.isFile(), "Runner package may not contain special entries");
      result.set(member, info.size);
      require(result.size <= MAX_PACKAGE_FILES + CONTROL_FILES.length, "Runner file count exceeds the limit");
    }
  }
  return result;
}

async function fileHash(file) {
  const digest = createHash("sha256");
  for await (const bytes of createReadStream(file)) digest.update(bytes);
  return digest.digest("hex");
}

export async function verifyRunnerDirectory(root, manifest) {
  const actual = await fileInventory(root);
  require(actual.size === manifest.package.files.length + CONTROL_FILES.length, "Runner filesystem inventory does not match");
  for (const file of manifest.package.files) {
    require(actual.get(file.path) === file.sizeBytes && await fileHash(path.join(root, file.path)) === file.sha256,
      `Runner file does not match its inventory: ${file.path}`);
  }
  for (const name of CONTROL_FILES) require(actual.has(name) && actual.get(name) <= MAX_METADATA_BYTES, "Missing or oversized Runner control file");
  const legacy = (await fs.readFile(path.join(root, "dittoe-runner.jar.sha256"), "utf8")).trim();
  require(legacy.match(/^([a-f0-9]{64})\s+\*?dittoe-runner\.jar$/)?.[1] === manifest.artifact.sha256, "Runner JAR checksum does not match");
  const checksums = await fs.readFile(path.join(root, "dittoe-runner.package.sha256"), "utf8");
  const expected = manifest.package.files.map((file) => `${file.sha256}  ${file.path}\n`).join("");
  require(checksums.replace(/\r\n/g, "\n") === expected, "Runner complete checksum file does not match");
  const binary = manifest.package.files.find((file) => /^drivers\/mariadb-java-client-[0-9.]+\.jar$/.test(file.path));
  const sourceName = path.posix.basename(binary.path.replace(/\.jar$/, "-sources.jar"));
  const noticePath = "drivers/MARIADB-CONNECTOR-J-NOTICE.txt";
  require(actual.get(noticePath) <= MAX_METADATA_BYTES, "Runner driver notice exceeds the size limit");
  const notice = await fs.readFile(path.join(root, noticePath), "utf8");
  require(!notice.includes("${") && notice.includes(sourceName) && notice.includes("LGPL-2.1-or-later"),
    "Runner driver notice is incomplete or unfiltered");
}

async function replaceRunnerDirectory(candidate, destination) {
  const parent = path.dirname(destination);
  await realDirectory(parent);
  let existing = false;
  try { await realDirectory(destination); existing = true; } catch (error) { if (error.code !== "ENOENT") throw error; }
  if (existing) {
    const allowed = new Set([...CONTROL_FILES, "dittoe-runner.jar", "dittoe-runner.json", "drivers", "licenses"]);
    require((await fs.readdir(destination)).every((name) => allowed.has(name)), "Existing Runner directory contains unmanaged files");
    const config = path.join(destination, "dittoe-runner.json");
    try {
      const info = await fs.lstat(config);
      require(info.isFile() && !info.isSymbolicLink(), "Runner runtime config must be a regular file");
      await fs.copyFile(config, path.join(candidate, "dittoe-runner.json"));
      await fs.chmod(path.join(candidate, "dittoe-runner.json"), 0o600);
    } catch (error) { if (error.code !== "ENOENT") throw error; }
  }
  const backup = path.join(parent, `.runner-previous-${randomUUID()}`);
  if (existing) await fs.rename(destination, backup);
  try { await fs.rename(candidate, destination); }
  catch (error) { if (existing) await fs.rename(backup, destination); throw error; }
  if (existing) await removeOwnedDirectory(parent, backup, ".runner-previous-");
}

export async function installRunnerPackage({ bytes, expectedSha256, destination }) {
  require(Buffer.isBuffer(bytes) && bytes.length > 0 && bytes.length <= MAX_RUNNER_PACKAGE_BYTES, "Runner archive exceeds the size limit");
  require(/^[a-f0-9]{64}$/.test(expectedSha256) && hash(bytes) === expectedSha256, "Runner archive checksum verification failed");
  const root = path.resolve(destination);
  await realDirectory(path.dirname(root));
  const temporary = await fs.mkdtemp(path.join(path.dirname(root), ".runner-package-"));
  await fs.chmod(temporary, 0o700);
  try {
    const archive = path.join(temporary, RUNNER_PACKAGE_ASSET);
    await fs.writeFile(archive, bytes, { mode: 0o600 });
    const entries = parseRunnerArchiveListing(runTar(["-tzf", archive]), runTar(["-tvzf", archive, "--numeric-owner"]));
    const manifestEntry = entries.find((entry) => entry.path === CONTROL_FILES[0] && !entry.directory);
    require(manifestEntry && manifestEntry.sizeBytes <= MAX_METADATA_BYTES, "Missing or oversized Runner manifest");
    const manifest = parseRunnerManifest(Buffer.from(runTar(["-xOzf", archive, "--", manifestEntry.rawName])));
    validateArchiveInventory(entries, manifest);
    const candidate = path.join(temporary, "payload");
    await fs.mkdir(candidate, { mode: 0o700 });
    runTar(["-xzf", archive, "--no-same-owner", "--no-same-permissions", "--no-acls", "--no-xattrs", "-C", candidate]);
    await verifyRunnerDirectory(candidate, manifest);
    await replaceRunnerDirectory(candidate, root);
    return { manifest, archiveSha256: expectedSha256, packageSha256: manifest.package.sha256,
      sha256: manifest.artifact.sha256, fileCount: manifest.package.files.length };
  } finally { await removeOwnedDirectory(path.dirname(root), temporary, ".runner-package-"); }
}
