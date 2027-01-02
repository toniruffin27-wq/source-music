// Source Music cloud backup Worker.
// Stores one metadata snapshot per backup code. Audio files never reach this Worker.
// The backup code is sent only in the X-Backup-Key header and hashed before use as the KV key.

const MAX_BYTES = 2 * 1024 * 1024;
const MIN_CODE = 12;
const MAX_CODE = 256;

function json(body, status = 200, extra = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...extra,
    },
  });
}

async function backupId(code) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(code));
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function validSnapshot(text) {
  if (text.length === 0 || text.length > MAX_BYTES) return false;
  try {
    const parsed = JSON.parse(text);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return false;
    if (parsed.version !== 1) return false;
    if (!Array.isArray(parsed.tracks) || !Array.isArray(parsed.playlists)) return false;
    if (!Array.isArray(parsed.recent) || !Array.isArray(parsed.savedSearches)) return false;
    return true;
  } catch {
    return false;
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname !== "/backup") return json({ error: "not found" }, 404);
    if (request.method === "OPTIONS") return new Response(null, { status: 204 });
    if (!["GET", "POST", "PUT"].includes(request.method)) {
      return json({ error: "method not allowed" }, 405, { Allow: "GET, POST, PUT, OPTIONS" });
    }
    const code = (request.headers.get("X-Backup-Key") || "").trim();
    if (code.length < MIN_CODE || code.length > MAX_CODE) {
      return json({ error: "backup code must be 12 to 256 characters" }, 400);
    }
    if (!env || !env.BACKUPS) return json({ error: "BACKUPS KV binding is not configured" }, 500);
    const id = await backupId(code);

    if (request.method === "GET") {
      const stored = await env.BACKUPS.get(id);
      if (stored === null) return json({ error: "no backup found for that code" }, 404);
      return new Response(stored, {
        status: 200,
        headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
      });
    }

    const text = await request.text();
    if (text.length > MAX_BYTES) return json({ error: "backup is larger than 2 MB" }, 413);
    if (!validSnapshot(text)) return json({ error: "invalid library snapshot" }, 400);
    await env.BACKUPS.put(id, text, { metadata: { updatedAt: Date.now(), bytes: text.length } });
    return json({ ok: true, bytes: text.length });
  },
};
