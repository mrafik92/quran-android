import assert from "node:assert/strict";
import { test } from "node:test";
import { handle } from "../src/index.js";

/** Workers KV, as far as the Worker uses it. */
class FakeKV {
  entries = new Map();
  async getWithMetadata(key) {
    const entry = this.entries.get(key);
    return entry ? { value: new Blob([entry.value]).stream(), metadata: entry.metadata } : { value: null, metadata: null };
  }
  async get(key) {
    return (await this.getWithMetadata(key)).value;
  }
  async put(key, value, options = {}) {
    this.entries.set(key, { value: await new Response(value).text(), metadata: options.metadata ?? {} });
  }
  async delete(key) {
    this.entries.delete(key);
  }
}

const TOKEN = "upload-token";
const APP = { "x-app-id": "io.github.mrafik92.quran" };
const AUTH = { authorization: `Bearer ${TOKEN}` };
const SHA = "a".repeat(64);
const env = () => ({ CONTENT: new FakeKV(), UPLOAD_TOKEN: TOKEN });
const call = (environment, method, path, headers = {}, body) =>
  handle(new Request(`https://content.example${path}`, { method, headers, body }), environment);

test("a surah uploaded by the job is served to the app", async () => {
  const e = env();
  const body = JSON.stringify({ chapter: 86, rows: [{ verse_key: "86:1", text: "نص" }] });
  const stored = await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/86", { ...AUTH, "x-content-sha256": SHA }, body);
  assert.equal(stored.status, 200);

  const served = await call(e, "GET", "/v1/tafsirs/14/chapters/86", APP);
  assert.equal(served.status, 200);
  assert.equal(served.headers.get("content-type"), "application/json; charset=utf-8");
  assert.equal(served.headers.get("etag"), `"${SHA}"`);
  assert.equal(await served.text(), body);
});

test("an unchanged surah answers 304 to the version the app already has", async () => {
  const e = env();
  await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", { ...AUTH, "x-content-sha256": SHA }, "{}");
  const again = await call(e, "GET", "/v1/tafsirs/14/chapters/1", { ...APP, "if-none-match": `"${SHA}"` });
  assert.equal(again.status, 304);
  assert.equal(await again.text(), "");
});

test("reads need the app's id", async () => {
  const e = env();
  await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", AUTH, "{}");
  assert.equal((await call(e, "GET", "/v1/tafsirs/14/chapters/1")).status, 403);
  assert.equal((await call(e, "GET", "/v1/tafsirs/14/chapters/1", { "x-app-id": "someone.else" })).status, 403);
});

test("writes need the upload token", async () => {
  const e = env();
  for (const headers of [{}, { authorization: "Bearer wrong" }, { authorization: TOKEN }, APP]) {
    assert.equal((await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", headers, "{}")).status, 401);
  }
  assert.equal(e.CONTENT.entries.size, 0);
});

test("a Worker without an upload token accepts no writes", async () => {
  const e = { CONTENT: new FakeKV() };
  assert.equal((await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", { authorization: "Bearer " }, "{}")).status, 401);
  assert.equal((await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", { authorization: "Bearer undefined" }, "{}")).status, 401);
});

test("the public routes never write or delete", async () => {
  const e = env();
  await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", AUTH, "{}");
  for (const method of ["PUT", "POST", "DELETE"]) {
    assert.equal((await call(e, method, "/v1/tafsirs/14/chapters/1", { ...APP, ...AUTH }, method === "DELETE" ? undefined : "x")).status, 405);
  }
  assert.equal(e.CONTENT.entries.get("tafsirs/14/chapters/1").value, "{}");
});

test("surahs outside 1 to 114 and unknown paths are not found", async () => {
  const e = env();
  for (const path of ["/v1/tafsirs/14/chapters/0", "/v1/tafsirs/14/chapters/115", "/v1/tafsirs/14/chapters/x", "/v1/other", "/"]) {
    assert.equal((await call(e, "GET", path, APP)).status, 404, path);
  }
  assert.equal((await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/115", AUTH, "{}")).status, 404);
  assert.equal((await call(e, "GET", "/v1/tafsirs/14/chapters/2", APP)).status, 404);
});

test("the manifest is public to the app and the sync state is not", async () => {
  const e = env();
  await call(e, "PUT", "/v1/admin/tafsirs/14/manifest", AUTH, '{"synced_at":"2026-11-30T00:00:00Z"}');
  await call(e, "PUT", "/v1/admin/state/tafsirs-14-production", AUTH, '{"sync_token":"secret"}');

  assert.equal(await (await call(e, "GET", "/v1/tafsirs/14", APP)).text(), '{"synced_at":"2026-11-30T00:00:00Z"}');
  assert.equal(await (await call(e, "GET", "/v1/admin/state/tafsirs-14-production", AUTH)).text(), '{"sync_token":"secret"}');
  assert.equal((await call(e, "GET", "/v1/admin/state/tafsirs-14-production", APP)).status, 401);
  assert.equal((await call(e, "GET", "/v1/state/tafsirs-14-production", APP)).status, 404);
});

test("the job can delete a surah, and a bad checksum header is refused", async () => {
  const e = env();
  await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", AUTH, "{}");
  assert.equal((await call(e, "DELETE", "/v1/admin/tafsirs/14/chapters/1", AUTH)).status, 200);
  assert.equal((await call(e, "GET", "/v1/tafsirs/14/chapters/1", APP)).status, 404);
  assert.equal((await call(e, "PUT", "/v1/admin/tafsirs/14/chapters/1", { ...AUTH, "x-content-sha256": "nope" }, "{}")).status, 400);
});
