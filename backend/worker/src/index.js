// Serves content that the sync job obtained through Quran Foundation's Content Sync to the Quran Android app.
// See "Content backend" in AGENTS.md. The Worker never calls Quran Foundation and holds none of its credentials.

/** The app names itself on every read. This keeps the content from being offered to others as a data feed. */
const APP_ID = "io.github.mrafik92.quran";

const MANIFEST = /^\/v1\/tafsirs\/(\d{1,6})$/;
const CHAPTER = /^\/v1\/tafsirs\/(\d{1,6})\/chapters\/(\d{1,3})$/;
const ADMIN_MANIFEST = /^\/v1\/admin\/tafsirs\/(\d{1,6})\/manifest$/;
const ADMIN_CHAPTER = /^\/v1\/admin\/tafsirs\/(\d{1,6})\/chapters\/(\d{1,3})$/;
const ADMIN_STATE = /^\/v1\/admin\/state\/([a-z0-9-]{1,64})$/;

const JSON_TYPE = "application/json; charset=utf-8";
/** The rate limit's window, which is when a refused reader may try again. */
const RETRY_AFTER_SECONDS = 10;

export default {
  fetch(request, env) {
    return handle(request, env);
  },
};

export async function handle(request, env) {
  const { pathname } = new URL(request.url);
  if (pathname.startsWith("/v1/admin/")) return admin(request, env, pathname);
  if (request.method !== "GET" && request.method !== "HEAD") return text(405, "Method not allowed");
  if (request.headers.get("x-app-id") !== APP_ID) return text(403, "Forbidden");
  if (await limited(request, env)) {
    return new Response("Too many requests", { status: 429, headers: { "retry-after": String(RETRY_AFTER_SECONDS) } });
  }

  let match = CHAPTER.exec(pathname);
  if (match && validChapter(match[2])) return read(request, env, chapterKey(match[1], match[2]));
  match = MANIFEST.exec(pathname);
  if (match) return read(request, env, manifestKey(match[1]));
  return text(404, "Not found");
}

/**
 * Whether this address has read too much in the last few seconds. The limit is set in wrangler.toml. Cloudflare
 * counts it per location and lets a burst overshoot, so it is a brake on abuse and not an exact quota. It sits
 * well above what downloading a tafsir needs, since people on one mobile network can share an address. The app
 * waits and retries on 429.
 */
async function limited(request, env) {
  if (!env.READS) return false;
  const { success } = await env.READS.limit({ key: request.headers.get("cf-connecting-ip") ?? "unknown" });
  return !success;
}

/** A stored document, or 304 when the app already has this version. */
async function read(request, env, key) {
  const { value, metadata } = await env.CONTENT.getWithMetadata(key, { type: "stream" });
  if (value === null) return text(404, "Not found");
  const headers = { "content-type": JSON_TYPE, "cache-control": "private, max-age=3600" };
  if (metadata?.sha256) {
    headers.etag = `"${metadata.sha256}"`;
    if (request.headers.get("if-none-match") === headers.etag) {
      await value.cancel();
      return new Response(null, { status: 304, headers });
    }
  }
  return new Response(request.method === "HEAD" ? null : value, { headers });
}

/** Writes from the sync job. Every admin route needs the upload token. */
async function admin(request, env, pathname) {
  if (!(await authorized(request, env))) return text(401, "Unauthorized");

  let match = ADMIN_CHAPTER.exec(pathname);
  if (match && validChapter(match[2])) return write(request, env, chapterKey(match[1], match[2]));
  match = ADMIN_MANIFEST.exec(pathname);
  if (match) return write(request, env, manifestKey(match[1]));
  match = ADMIN_STATE.exec(pathname);
  if (match) {
    // The sync token is private to the job, so it is read back through the admin route only.
    if (request.method === "GET") {
      const value = await env.CONTENT.get(stateKey(match[1]), { type: "stream" });
      return value === null ? text(404, "Not found") : new Response(value, { headers: { "content-type": JSON_TYPE } });
    }
    return write(request, env, stateKey(match[1]));
  }
  return text(404, "Not found");
}

async function write(request, env, key) {
  if (request.method === "DELETE") {
    await env.CONTENT.delete(key);
    return text(200, "Deleted");
  }
  if (request.method !== "PUT") return text(405, "Method not allowed");
  if (request.body === null) return text(400, "Empty body");
  const sha256 = request.headers.get("x-content-sha256");
  if (sha256 !== null && !/^[0-9a-f]{64}$/.test(sha256)) return text(400, "Bad x-content-sha256");
  // The body is passed through as a stream, so a long surah costs no processing time here.
  await env.CONTENT.put(key, request.body, { metadata: sha256 ? { sha256 } : {} });
  return text(200, "Stored");
}

/** Compares digests of the two tokens, so the time taken says nothing about where they differ. */
async function authorized(request, env) {
  const expected = env.UPLOAD_TOKEN;
  const header = request.headers.get("authorization") ?? "";
  if (!expected || !header.startsWith("Bearer ")) return false;
  const [given, wanted] = await Promise.all([digest(header.slice(7)), digest(expected)]);
  let difference = 0;
  for (let index = 0; index < wanted.length; index++) difference |= given[index] ^ wanted[index];
  return difference === 0;
}

async function digest(value) {
  return new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value)));
}

const validChapter = (chapter) => Number(chapter) >= 1 && Number(chapter) <= 114;
const chapterKey = (tafsir, chapter) => `tafsirs/${Number(tafsir)}/chapters/${Number(chapter)}`;
const manifestKey = (tafsir) => `tafsirs/${Number(tafsir)}/manifest`;
const stateKey = (name) => `state/${name}`;
const text = (status, body) => new Response(body, { status, headers: { "content-type": "text/plain; charset=utf-8" } });
