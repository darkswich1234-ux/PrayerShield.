/**
 * Prayer Shield streak API.
 *
 * Public read, key-protected write. A device generates a random handle and a
 * secret; only the secret's SHA-256 ever reaches this Worker, and only a
 * snapshot of the streak is stored — never prayer times, location or a real name.
 *
 *   GET  /v1/streaks/:handle   public JSON, or an HTML card when a browser asks
 *   POST /v1/streaks/:handle   publish a snapshot, header x-streak-key: <secret>
 *   GET  /v1/leaderboard       this week's race, top 20
 */

const HANDLE_RE = /^[a-z0-9-]{3,24}$/;
const MAX_NAME = 24;
const MIN_PUBLISH_GAP_MS = 15_000;
const MAX_VALUE = 100_000;
const WINDOW_DAYS = 7;
const LEADERBOARD_SIZE = 20;

const SCHEMA = `CREATE TABLE IF NOT EXISTS streaks (
  handle TEXT PRIMARY KEY,
  key_hash TEXT NOT NULL,
  name TEXT NOT NULL DEFAULT '',
  streak INTEGER NOT NULL DEFAULT 0,
  best INTEGER NOT NULL DEFAULT 0,
  days INTEGER NOT NULL DEFAULT 0,
  week INTEGER NOT NULL DEFAULT 0,
  beads TEXT NOT NULL DEFAULT '00000',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
)`;

let schemaReady = false;

async function ensureSchema(env) {
  if (schemaReady) return;
  await env.DB.prepare(SCHEMA).run();
  // Older deployments created the table without the weekly column.
  try {
    await env.DB.prepare("ALTER TABLE streaks ADD COLUMN week INTEGER NOT NULL DEFAULT 0").run();
  } catch {
    /* column already exists */
  }
  schemaReady = true;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: { Allow: "GET, POST, DELETE, OPTIONS" } });
    }
    if (url.pathname === "/") return html(landingPage());

    try {
      await ensureSchema(env);

      if (url.pathname === "/v1/leaderboard") {
        if (request.method !== "GET") return json({ error: "method_not_allowed" }, 405);
        return await leaderboard(env, request);
      }

      const match = url.pathname.match(/^\/v1\/streaks\/([^/]+)$/);
      if (!match) return json({ error: "not_found" }, 404);

      const handle = decodeURIComponent(match[1]);
      if (!HANDLE_RE.test(handle)) return json({ error: "invalid_handle" }, 400);

      if (request.method === "GET") return await readStreak(env, handle, request);
      if (request.method === "POST") return await publishStreak(request, env, handle);
      if (request.method === "DELETE") return await deleteStreak(request, env, handle);
      return json({ error: "method_not_allowed" }, 405);
    } catch {
      return json({ error: "server_error" }, 500);
    }
  },
};

async function readStreak(env, handle, request) {
  const row = await env.DB.prepare(
    "SELECT handle, name, streak, best, days, week, beads, updated_at FROM streaks WHERE handle = ?"
  )
    .bind(handle)
    .first();

  if (!row) {
    return wantsHtml(request) ? html(notFoundPage(handle), 404) : json({ error: "not_found" }, 404);
  }

  const view = toView(row);
  return wantsHtml(request) ? html(streakPage(view)) : json(view);
}

async function leaderboard(env, request) {
  const { results } = await env.DB.prepare(
    `SELECT handle, name, streak, week, days FROM streaks
     ORDER BY week DESC, streak DESC, updated_at DESC
     LIMIT ?`
  )
    .bind(LEADERBOARD_SIZE)
    .all();

  const rows = (results || []).map((row, index) => ({
    rank: index + 1,
    handle: row.handle,
    name: row.name || row.handle,
    streak: row.streak,
    week: row.week,
  }));

  const payload = { week: currentWeekKey(), entries: rows };
  return wantsHtml(request) ? html(leaderboardPage(payload)) : json(payload);
}

async function publishStreak(request, env, handle) {
  const key = request.headers.get("x-streak-key") || "";
  if (key.length < 20 || key.length > 128) return json({ error: "missing_key" }, 401);

  let body;
  try {
    body = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }

  const streak = clampInt(body.streak);
  const best = Math.max(clampInt(body.best), streak);
  const days = Math.max(clampInt(body.days), streak);
  const week = Math.min(WINDOW_DAYS, clampInt(body.week));
  const beads = String(body.beads ?? "").replace(/[^01]/g, "").slice(0, 5).padEnd(5, "0");
  const name = cleanName(body.name) || handle;

  const hash = await sha256hex(key);
  const now = Date.now();

  const existing = await env.DB.prepare("SELECT key_hash, updated_at FROM streaks WHERE handle = ?")
    .bind(handle)
    .first();

  if (existing) {
    if (existing.key_hash !== hash) return json({ error: "forbidden" }, 403);
    const elapsed = now - existing.updated_at;
    if (elapsed < MIN_PUBLISH_GAP_MS) {
      return json({ error: "too_fast", retry_after_ms: MIN_PUBLISH_GAP_MS - elapsed }, 429);
    }
    await env.DB.prepare(
      "UPDATE streaks SET name = ?, streak = ?, best = ?, days = ?, week = ?, beads = ?, updated_at = ? WHERE handle = ?"
    )
      .bind(name, streak, best, days, week, beads, now, handle)
      .run();
  } else {
    await env.DB.prepare(
      "INSERT INTO streaks (handle, key_hash, name, streak, best, days, week, beads, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
    )
      .bind(handle, hash, name, streak, best, days, week, beads, now, now)
      .run();
  }

  return json(toView({ handle, name, streak, best, days, week, beads, updated_at: now }), 200);
}

/**
 * Removes a published streak. Only the device holding the handle's key can do it,
 * which is also the "take my streak down" control the app exposes.
 */
async function deleteStreak(request, env, handle) {
  const key = request.headers.get("x-streak-key") || "";
  if (key.length < 20 || key.length > 128) return json({ error: "missing_key" }, 401);

  const row = await env.DB.prepare("SELECT key_hash FROM streaks WHERE handle = ?")
    .bind(handle)
    .first();
  if (!row) return json({ error: "not_found" }, 404);

  if (row.key_hash !== (await sha256hex(key))) return json({ error: "forbidden" }, 403);

  await env.DB.prepare("DELETE FROM streaks WHERE handle = ?").bind(handle).run();
  return json({ deleted: true, handle }, 200);
}

function toView(row) {
  return {
    handle: row.handle,
    name: row.name,
    streak: row.streak,
    best: row.best,
    days: row.days,
    week: row.week ?? 0,
    beads: row.beads,
    updated_at: new Date(row.updated_at).toISOString(),
  };
}

function clampInt(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return 0;
  return Math.max(0, Math.min(MAX_VALUE, Math.trunc(number)));
}

function cleanName(value) {
  return String(value ?? "")
    .replace(/[^\p{L}\p{N} ._'-]/gu, "")
    .trim()
    .slice(0, MAX_NAME);
}

function currentWeekKey() {
  const now = new Date();
  const monday = new Date(now);
  monday.setUTCDate(now.getUTCDate() - ((now.getUTCDay() + 6) % 7));
  return monday.toISOString().slice(0, 10);
}

async function sha256hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

function wantsHtml(request) {
  return (request.headers.get("accept") || "").includes("text/html");
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

function html(body, status = 200) {
  return new Response(body, {
    status,
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "referrer-policy": "no-referrer",
      "x-content-type-options": "nosniff",
    },
  });
}

function escapeHtml(value) {
  return String(value)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

const STYLES = `
  :root { color-scheme: dark; }
  * { box-sizing: border-box; }
  body {
    margin: 0; min-height: 100vh; display: grid; place-items: center;
    font-family: ui-sans-serif, system-ui, -apple-system, "Segoe UI", sans-serif;
    background: radial-gradient(120% 90% at 50% 0%, #1b2a4e 0%, #0e1b3d 55%, #080f22 100%);
    color: #f8f6f1; padding: 24px;
  }
  .card {
    width: 100%; max-width: 420px; border-radius: 28px; padding: 26px;
    background: rgba(248, 246, 241, 0.06);
    border: 1px solid rgba(227, 200, 143, 0.22);
    text-align: center; backdrop-filter: blur(6px);
  }
  .eyebrow { letter-spacing: .18em; font-size: 11px; color: #e3c88f; text-transform: uppercase; }
  h1 { font-size: 24px; margin: 12px 0 2px; font-weight: 700; }
  .number { font-size: 88px; line-height: 1; font-weight: 800; margin: 8px 0 0; }
  .label { color: #9aa7c0; font-size: 12px; letter-spacing: .14em; text-transform: uppercase; }
  .beads { display: flex; justify-content: center; gap: 12px; margin: 24px 0 4px; }
  .bead { width: 18px; height: 18px; border-radius: 50%; border: 2px solid #e3c88f; }
  .bead.on { background: #8fa596; border-color: #8fa596; }
  .meta { color: #9aa7c0; font-size: 12px; margin-top: 14px; }
  .empty { color: #9aa7c0; font-size: 14px; margin-top: 16px; }
  ol { list-style: none; margin: 16px 0 0; padding: 0; }
  li { display: flex; align-items: center; gap: 10px; padding: 9px 0; border-bottom: 1px solid rgba(248,246,241,.07); font-size: 14px; }
  li .rank { width: 26px; color: #e3c88f; font-weight: 700; }
  li .who { flex: 1; text-align: left; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  li .pts { color: #8fa596; font-weight: 700; }
`;

function streakPage(view) {
  const beads = view.beads
    .split("")
    .map((on) => `<span class="bead${on === "1" ? " on" : ""}"></span>`)
    .join("");
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>${escapeHtml(view.name || view.handle)} — Prayer Shield streak</title>
<style>${STYLES}</style></head>
<body><main class="card">
  <div class="eyebrow">Prayer Shield</div>
  <h1>${escapeHtml(view.name || view.handle)}</h1>
  <div class="number">${view.streak}</div>
  <div class="label">day streak</div>
  <div class="beads">${beads}</div>
  <div class="meta">Best ${view.best} · ${view.days} days kept</div>
  <div class="meta">Updated ${escapeHtml(new Date(view.updated_at).toUTCString())}</div>
</main></body></html>`;
}

function leaderboardPage(payload) {
  const rows = payload.entries
    .map(
      (entry) =>
        `<li><span class="rank">${entry.rank}</span><span class="who">${escapeHtml(
          entry.name
        )}</span><span class="pts">${entry.week}/7</span></li>`
    )
    .join("");
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>This week's race — Prayer Shield</title>
<style>${STYLES}</style></head>
<body><main class="card">
  <div class="eyebrow">Weekly trophy race</div>
  <h1>Week of ${escapeHtml(payload.week)}</h1>
  <ol>${rows || `<p class="empty">Nobody has raced yet this week.</p>`}</ol>
</main></body></html>`;
}

function notFoundPage(handle) {
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>No such streak — Prayer Shield</title>
<style>${STYLES}</style></head>
<body><main class="card">
  <div class="eyebrow">Prayer Shield</div>
  <h1>${escapeHtml(handle)}</h1>
  <p class="empty">This streak has not been published yet.</p>
</main></body></html>`;
}

function landingPage() {
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Prayer Shield streak API</title>
<style>${STYLES}</style></head>
<body><main class="card">
  <div class="eyebrow">Prayer Shield</div>
  <h1>Streak API</h1>
  <p class="empty">Streaks are published from the app under a random handle.
  Each handle is claimed by a key only the phone holds.</p>
</main></body></html>`;
}
