import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

import { PLATFORM_IMAGES } from "./platform-images.mjs";

export const ARTEMIS_NETTY_VERSION = "4.1.136.Final";
export const LOCAL_ARTEMIS_IMAGE = "everyarrow-artemis:local";
export const LOCAL_POSTGRES_IMAGE = "everyarrow-postgres:local";

const MODULE_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_ROOT = path.resolve(MODULE_DIR, "..");

export async function copyRuntimeImageContexts(targetDir) {
  await copyContainerfile({
    source: path.join(INSTALLER_ROOT, "artemis", "Containerfile"),
    destination: path.join(targetDir, "docker", "artemis", "Containerfile"),
    defaults: [
      ["ARG ARTEMIS_BASE_IMAGE", `ARG ARTEMIS_BASE_IMAGE=${PLATFORM_IMAGES.artemis}`],
      ["ARG NETTY_VERSION", `ARG NETTY_VERSION=${ARTEMIS_NETTY_VERSION}`],
    ],
  });
  await copyContainerfile({
    source: path.join(INSTALLER_ROOT, "postgres", "Containerfile"),
    destination: path.join(targetDir, "docker", "postgres", "Containerfile"),
    defaults: [
      ["ARG POSTGRES_BASE_IMAGE", `ARG POSTGRES_BASE_IMAGE=${PLATFORM_IMAGES.postgres}`],
    ],
  });
}

export function artemisComposeImageBlock() {
  return `    image: ${LOCAL_ARTEMIS_IMAGE}
    pull_policy: build
    build:
      context: ./docker/artemis
      dockerfile: Containerfile
      args:
        ARTEMIS_BASE_IMAGE: ${PLATFORM_IMAGES.artemis}
        NETTY_VERSION: ${ARTEMIS_NETTY_VERSION}`;
}

export function postgresComposeImageBlock({ build = true } = {}) {
  if (!build) {
    return `    image: ${LOCAL_POSTGRES_IMAGE}
    pull_policy: never`;
  }
  return `    image: ${LOCAL_POSTGRES_IMAGE}
    pull_policy: build
    build:
      context: ./docker/postgres
      dockerfile: Containerfile
      args:
        POSTGRES_BASE_IMAGE: ${PLATFORM_IMAGES.postgres}`;
}

async function copyContainerfile({ source, destination, defaults }) {
  let content = await fs.readFile(source, "utf8");
  for (const [placeholder, replacement] of defaults) {
    content = content.replace(placeholder, replacement);
  }
  await fs.mkdir(path.dirname(destination), { recursive: true });
  await fs.writeFile(destination, content);
}
