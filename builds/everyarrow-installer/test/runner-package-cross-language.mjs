// Called only with disposable PowerShell-generated fixtures, never a runtime.
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import { installRunnerPackage } from "../lib/runner-package.mjs";
const [archive, expectedSha256, destination, expectedPackageSha256] = process.argv.slice(2);
const result = await installRunnerPackage({ bytes: await fs.readFile(archive), expectedSha256, destination });
assert.equal(result.packageSha256, expectedPackageSha256);
assert.equal(result.fileCount, 17);
console.log("PASS: Node consumer accepts the PowerShell-generated archive/inventory/payload digest.");
