import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

import {
  PLATFORM_IMAGES,
  PLATFORM_IMAGE_VERSIONS,
} from "../lib/platform-images.mjs";
import {
  ARTEMIS_NETTY_VERSION,
} from "../lib/runtime-image-contexts.mjs";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_ROOT = path.resolve(TEST_DIR, "..");
const REPO_ROOT = path.resolve(INSTALLER_ROOT, "..", "..");

test("pins every reviewed platform image to an immutable manifest", () => {
  for (const [component, image] of Object.entries(PLATFORM_IMAGES)) {
    assert.match(image, /:[^@\s]+@sha256:[a-f0-9]{64}$/, `${component} must include a release tag and digest`);
    assert.doesNotMatch(image, /:latest(?:-|@|$)/, `${component} must not use latest`);
  }
});

test("keeps the Artemis broker aligned with Maven and off the host network", async () => {
  const [installerSource, eventManagerPom, utilitiesPom] = await Promise.all([
    fs.readFile(path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"), "utf8"),
    fs.readFile(path.join(REPO_ROOT, "event-manager", "pom.xml"), "utf8"),
    fs.readFile(path.join(REPO_ROOT, "utilities", "pom.xml"), "utf8"),
  ]);

  const expectedVersion = PLATFORM_IMAGE_VERSIONS.artemis;
  assert.equal(mavenProperty(eventManagerPom, "artemis.version"), expectedVersion);
  assert.equal(mavenProperty(utilitiesPom, "artemis.version"), expectedVersion);
  assert.equal(mavenProperty(eventManagerPom, "netty.version"), ARTEMIS_NETTY_VERSION);

  assert.doesNotMatch(installerSource, /apache\/activemq-artemis|latest-alpine/);
  assert.match(installerSource, /copyRuntimeImageContexts\(targetDir\)/);
  assert.match(installerSource, /artemisComposeImageBlock\(\)/);
  assert.doesNotMatch(installerSource, /ARTEMIS_PORT|ARTEMIS_CONSOLE_PORT/);
  assert.match(installerSource, /artemisPassword:[\s\S]*randomBytes\(32\)\.toString\("base64url"\)/);
  assert.match(installerSource, /ARTEMIS_PASSWORD: \\\$\{ARTEMIS_PASSWORD\}/);
  assert.match(installerSource, /EXTRA_ARGS: "--no-web .*--no-stomp-acceptor/);
  assert.match(installerSource, /broker-internal:\s+internal: true/);
  assert.match(installerSource, /a\.mode !== "aws"/);
  assert.match(installerSource, /SWARM_AMQ_BIND_ADDRESS}:61616:61616/);
  assert.match(installerSource, /privateIpv4Value/);
  assert.doesNotMatch(installerSource, /JMS_USERNAME=everyarrow|JMS_PASSWORD=everyarrow/);
});

test("uses maintained runtime release lines", () => {
  assert.match(PLATFORM_IMAGES.postgres, /^postgres:16\..*-alpine3\.24@sha256:/);
  assert.match(PLATFORM_IMAGES.java, /^eclipse-temurin:21\..*-jre-ubi10-minimal@sha256:/);
  assert.match(PLATFORM_IMAGES.node, /^node:24\./);
  assert.match(PLATFORM_IMAGES.nginx, /^nginx:1\.30\./);
  assert.match(PLATFORM_IMAGES.keycloak, /^quay\.io\/keycloak\/keycloak:26\./);
});

test("runs Java workloads as non-root users with a bounded identity-volume initializer", async () => {
  const [installerSource, eventManagerDockerfile] = await Promise.all([
    fs.readFile(path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"), "utf8"),
    fs.readFile(path.join(REPO_ROOT, "event-manager", "Dockerfile"), "utf8"),
  ]);

  assert.match(eventManagerDockerfile, /^FROM eclipse-temurin:21\..*-jre-ubi10-minimal@sha256:/m);
  assert.match(eventManagerDockerfile, /^USER 10001:10001$/m);
  assert.match(eventManagerDockerfile, /COPY --chown=10001:10001/);
  assert.match(
    installerSource,
    /user: "\\\$\{EVERYARROW_HOST_UID:-1000\}:\\\$\{EVERYARROW_HOST_GID:-1000\}"/,
  );
  assert.match(installerSource, /group_add:\s+- "\\\$\{EVERYARROW_HOST_GID:-1000\}"/);
  assert.match(installerSource, /path\.join\(answers\.workspaceDir, "runner-artifacts"\)/);
  assert.match(installerSource, /await fs\.chmod\(absolutePath, 0o775\)/);
  assert.match(
    installerSource,
    /docker\/config\/ea\.env", content: eventManagerEnv\(a\), mode: 0o640/,
  );
  const initializerStart = installerSource.indexOf("  installation-identity-permissions:");
  const initializerEnd = installerSource.indexOf("  event-manager:", initializerStart);
  assert.ok(initializerStart >= 0 && initializerEnd > initializerStart);
  const initializer = installerSource.slice(initializerStart, initializerEnd);
  assert.match(initializer, /user: "0:0"/);
  assert.match(initializer, /restart: "no"/);
  assert.match(initializer, /entrypoint: \["\/bin\/sh", "-c"\]/);
  assert.doesNotMatch(installerSource.replace(initializer, ""), /user: "0:0"/);
});

test("packages one canonical DITTOE runner artifact", async () => {
  const installerSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );

  assert.match(installerSource, /docker\/runner\/dittoe-runner\.jar/);
  assert.match(installerSource, /docker\/runner\/dittoe-runner\.json/);
  assert.doesNotMatch(installerSource, /docker\/runner\/runner\.jar/);
  assert.doesNotMatch(installerSource, /tap-runner\.(?:jar|json)/);
  assert.doesNotMatch(installerSource, /execution-\*-shaded\.jar/);
});

function mavenProperty(pom, propertyName) {
  const match = pom.match(new RegExp(`<${propertyName}>([^<]+)</${propertyName}>`));
  assert.ok(match, `Missing Maven property ${propertyName}`);
  return match[1];
}
