import assert from "node:assert/strict";
import fs from "node:fs/promises";
import { EventEmitter } from "node:events";
import { PassThrough } from "node:stream";
import test from "node:test";
import { hash } from "./runner-package-fixture.mjs";
const source = (await fs.readFile(new URL("../bin/create-everyarrow.mjs", import.meta.url), "utf8")).replaceAll("\r\n", "\n");
function definition(name) {
  const position = source.indexOf(`function ${name}(`);
  const start = source.slice(Math.max(0, position - 6), position) === "async " ? position - 6 : position;
  const endOffset = source.slice(position + 1).search(/\n(?:async )?function /);
  assert.ok(start >= 0 && endOffset > 0);
  return source.slice(start, position + 1 + endOffset);
}

test("release consumer selects one package and checksum from the same release", async () => {
  const bytes = Buffer.from("verified fixture archive bytes");
  const checksum = Buffer.from(`${hash(bytes)}  dittoe-runner.package.tar.gz\n`);
  const downloaded = [];
  const download = Function("requestGithubAsset", "sha256", "formatBytes", "console",
    `${definition("downloadVerifiedReleaseAsset")}; return downloadVerifiedReleaseAsset;`)(
    async (url, token, label, maxBytes) => { downloaded.push({url, token, maxBytes}); return url === "fixture-archive" ? bytes : checksum; },
    hash, String, {log() {}},
  );
  const release = { tag_name: "fixture-release", assets: [
    { name: "dittoe-runner.package.tar.gz", size: bytes.length, url: "fixture-archive" },
    { name: "dittoe-runner.package.tar.gz.sha256", size: checksum.length, url: "fixture-checksum" },
    { name: "dittoe-runner.jar", size: 1, url: "unused-legacy-jar" },
  ] };
  const result = await download({ repository: "fixture/product", release, token: "fixture-token", assetPattern: /^dittoe-runner\.package\.tar\.gz$/, maxBytes: 1024 });
  assert.deepEqual(result.bytes, bytes);
  assert.deepEqual(downloaded.map((request) => request.url), ["fixture-archive", "fixture-checksum"]);
  assert.deepEqual(downloaded.map((request) => request.maxBytes), [1024, 4096]);
  release.assets.push({ ...release.assets[1] });
  await assert.rejects(download({ repository: "fixture/product", release, token: "", assetPattern: /^dittoe-runner\.package\.tar\.gz$/, maxBytes: 1024 }), /exactly one checksum/);
});

for (const [name, contentLength] of [["declared size", "99"], ["stream size", "0"]]) {
  test(`bounded transport rejects excessive ${name} without real HTTP`, async () => {
    const client = {get(url, options, callback) {
      const request = new EventEmitter();
      request.setTimeout = () => {};
      request.destroy = (error) => request.emit("error", error);
      const response = new PassThrough();
      response.headers = {"content-length": contentLength};
      response.statusCode = 200;
      queueMicrotask(() => { callback(response); response.end(Buffer.from("too many bytes")); });
      return request;
    }};
    const requestBuffer = Function("http", "https", "formatBytes", `${definition("requestBuffer")}; return requestBuffer;`)(client, client, String);
    await assert.rejects(requestBuffer("https://api.github.com/fixture", { maxBytes: 4 }), /size limit/);
  });
}
