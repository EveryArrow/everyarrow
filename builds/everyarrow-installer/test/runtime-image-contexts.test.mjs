import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { PLATFORM_IMAGES } from "../lib/platform-images.mjs";
import {
  ARTEMIS_NETTY_VERSION,
  LOCAL_ARTEMIS_IMAGE,
  LOCAL_POSTGRES_IMAGE,
  artemisComposeImageBlock,
  copyRuntimeImageContexts,
  postgresComposeImageBlock,
} from "../lib/runtime-image-contexts.mjs";

test("copies checksum-pinned hardened runtime image contexts", async (t) => {
  const targetDir = await fs.mkdtemp(path.join(os.tmpdir(), "everyarrow-runtime-images-"));
  t.after(() => fs.rm(targetDir, { recursive: true, force: true }));

  await copyRuntimeImageContexts(targetDir);

  const [artemis, postgres] = await Promise.all([
    fs.readFile(path.join(targetDir, "docker", "artemis", "Containerfile"), "utf8"),
    fs.readFile(path.join(targetDir, "docker", "postgres", "Containerfile"), "utf8"),
  ]);

  assert.match(artemis, new RegExp(`ARG ARTEMIS_BASE_IMAGE=${escapeRegex(PLATFORM_IMAGES.artemis)}`));
  assert.match(artemis, new RegExp(`ARG NETTY_VERSION=${escapeRegex(ARTEMIS_NETTY_VERSION)}`));
  assert.match(artemis, /sha256sum -c -/);
  assert.equal((artemis.match(/^\s*fetch netty-/gm) ?? []).length, 16);
  assert.match(artemis, /rm -f \/opt\/artemis\/lib\/netty-\*-4\.1\.135\.Final\*\.jar/);
  assert.match(artemis, /USER artemis/);

  assert.match(postgres, new RegExp(`ARG POSTGRES_BASE_IMAGE=${escapeRegex(PLATFORM_IMAGES.postgres)}`));
  assert.match(postgres, /apk add --no-cache bash su-exec/);
  assert.match(postgres, /test -x \/bin\/bash/);
  assert.match(postgres, /rm -f \/usr\/local\/bin\/gosu \/usr\/local\/bin\/su-exec/);
  assert.match(postgres, /ln -s \/sbin\/su-exec \/usr\/local\/bin\/gosu/);
});

test("renders local immutable derivative images into Compose", () => {
  const postgres = postgresComposeImageBlock();
  const postgresReuse = postgresComposeImageBlock({ build: false });
  const artemis = artemisComposeImageBlock();

  assert.match(postgres, new RegExp(`image: ${escapeRegex(LOCAL_POSTGRES_IMAGE)}`));
  assert.match(postgres, /pull_policy: build/);
  assert.match(postgres, /context: \.\/docker\/postgres/);
  assert.match(postgres, new RegExp(`POSTGRES_BASE_IMAGE: ${escapeRegex(PLATFORM_IMAGES.postgres)}`));

  assert.match(postgresReuse, /pull_policy: never/);
  assert.doesNotMatch(postgresReuse, /build:/);

  assert.match(artemis, new RegExp(`image: ${escapeRegex(LOCAL_ARTEMIS_IMAGE)}`));
  assert.match(artemis, /pull_policy: build/);
  assert.match(artemis, /context: \.\/docker\/artemis/);
  assert.match(artemis, new RegExp(`ARTEMIS_BASE_IMAGE: ${escapeRegex(PLATFORM_IMAGES.artemis)}`));
  assert.match(artemis, new RegExp(`NETTY_VERSION: ${escapeRegex(ARTEMIS_NETTY_VERSION)}`));
});

function escapeRegex(value) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}
