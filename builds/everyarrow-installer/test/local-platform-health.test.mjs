import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_SOURCE = path.resolve(TEST_DIR, "../bin/create-everyarrow.mjs");

test("skips strict platform backend health checks only for local installations", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(
    source,
    /EA_LOCAL_DEV_SKIP_PLATFORM_HEALTHCHECKS=\$\{a\.mode === "cloud" \? "false" : "true"\}/,
  );
});
