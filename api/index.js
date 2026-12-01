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
const COACH_DAILY_LIMIT = 5;
const COACH_MAX_TIPS = 3;
// Groq retired llama-3.3-70b-versatile and llama-3.1-8b-instant on 2026-08-16.
const GROQ_MODELS = ["openai/gpt-oss-20b", "openai/gpt-oss-120b", "qwen/qwen3.8-27b"];
const GEMINI_MODELS = ["gemini-3.8-flash", "gemini-3.1-flash-lite", "gemini-3.1-pro-preview"];
const COACH_ALLOWED_MODELS = [...GROQ_MODELS, ...GEMINI_MODELS];
const GROQ_URL = "https://api.groq.com/openai/v1/chat/completions";
// Gemini exposes the same OpenAI request shape, so one builder serves both providers.
const GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
// Vision-capable, so the model can look at the stills instead of only the timings.
const GROQ_VISION_MODEL = "qwen/qwen3.8-27b";
const GEMINI_VISION_MODEL = "gemini-3.8-flash";
const MAX_FRAMES = 2;
const MAX_FRAME_CHARS = 300_000;
const ADMIN_COOKIE = "ps_admin";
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
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)"
  ).run();
  await env.DB.prepare(
    "CREATE TABLE IF NOT EXISTS coach_usage (handle TEXT NOT NULL, day TEXT NOT NULL, calls INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (handle, day))"
  ).run();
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

    if (url.pathname === "/admin" || url.pathname.startsWith("/admin/")) {
      try {
        await ensureSchema(env);
        return await adminRoutes(request, env, url);
      } catch {
        return html(errorPage("The admin page could not load."), 500);
      }
    }

    if (url.pathname === "/v1/coach") {
      if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
      try {
        await ensureSchema(env);
        return await coach(request, env);
      } catch {
        return json({ error: "server_error" }, 500);
      }
    }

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
  li .handle { display: block; font-size: 11px; color: #9aa7c0; font-weight: 400; }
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
    .map((entry) => {
      // A chosen name can be copied by anyone; the immutable handle underneath it
      // is what tells two racers with the same name apart on this public page too.
      const handle =
        entry.handle && entry.handle !== entry.name
          ? `<span class="handle">@${escapeHtml(entry.handle)}</span>`
          : "";
      return `<li><span class="rank">${entry.rank}</span><span class="who">${escapeHtml(
        entry.name
      )}${handle}</span><span class="pts">${entry.week}/7</span></li>`;
    })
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

/* --------------------------------------------------------------- coaching */

const COACH_SYSTEM_PROMPT =
  "You coach salah pace from measured timings. Never judge whether a prayer is valid. " +
  "Reply with a JSON array of exactly 3 strings. Each string is one sentence of advice that names " +
  "a posture, quotes the seconds measured for it, and says what to do — slow down, hold longer, " +
  "move on sooner. Never restate the numbers as a list, never give generic advice, no markdown. " +
  "Example: \"Sujud averaged 1s — hold each sujud for at least 3s before rising.\"";

const COACH_VISION_PROMPT =
  "You also receive still frames from the camera, in the order listed. Look at the body in them: " +
  "back and neck line in sujud, elbows and knees in ruku, where the gaze is, whether the spine is " +
  "straight in qiyam. Say what you can actually see in a frame, tie it to the seconds measured for " +
  "that posture, and still keep each tip to one sentence.";

const COACH_REPAIR_PROMPT =
  "The previous answer read like a list of measurements, not advice. Reply again with a JSON array " +
  "of exactly 3 sentences. Each must name a posture (qiyam, ruku, sujud or jalsa), quote its " +
  "measured seconds, and tell the person what to change.";

const ADVICE_WORDS =
  "hold|slow|speed|pause|steady|extend|shorten|breathe|settle|wait|linger|count|ease|move|" +
  "straighten|lower|raise|lift|drop|aim|keep|align|square|level|tuck|rest|relax|focus|glance|pace";

/** Wider than the strictest sunnah reading on purpose: the tips flag outliers, not violations. */
const PACE_NORMS = {
  standing: [8, 20],
  ruku: [4, 12],
  sujud: [3, 8],
  jalsa: [2, 6],
};

async function getSetting(env, key) {
  const row = await env.DB.prepare("SELECT value FROM settings WHERE key = ?").bind(key).first();
  return row ? row.value : null;
}

async function setSetting(env, key, value) {
  await env.DB.prepare(
    "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value"
  )
    .bind(key, value)
    .run();
}

async function deleteSetting(env, key) {
  await env.DB.prepare("DELETE FROM settings WHERE key = ?").bind(key).run();
}

/** Which API a model id belongs to. The app only ever picks a model id. */
function coachProvider(model) {
  return model.startsWith("gemini-") ? "gemini" : "groq";
}

async function providerKey(env, provider) {
  if (provider === "gemini") {
    return (await getSetting(env, "gemini_api_key")) || env.GEMINI_API_KEY || "";
  }
  return (await getSetting(env, "groq_api_key")) || env.GROQ_API_KEY || "";
}

async function coach(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }

  const handle = String(body.handle || "");
  if (!HANDLE_RE.test(handle)) return json({ error: "invalid_handle" }, 400);

  const key = request.headers.get("x-streak-key") || "";
  if (key.length < 20 || key.length > 128) return json({ error: "missing_key" }, 401);

  const row = await env.DB.prepare("SELECT key_hash FROM streaks WHERE handle = ?").bind(handle).first();
  if (!row) return json({ error: "unknown_handle" }, 404);
  if (row.key_hash !== (await sha256hex(key))) return json({ error: "forbidden" }, 403);

  const session = sanitizeSession(body.session);
  if (!session) return json({ error: "invalid_session" }, 400);

  const configuredModel = await getSetting(env, "coach_model");
  const model = COACH_ALLOWED_MODELS.includes(configuredModel)
    ? configuredModel
    : COACH_ALLOWED_MODELS[0];

  // The key lives in the admin settings (or a Worker secret), never in the app.
  const provider = coachProvider(model);
  const apiKey = await providerKey(env, provider);
  if (!apiKey) {
    return json(
      {
        error: "not_configured",
        message:
          provider === "gemini"
            ? "Coaching is not set up yet. Add a Gemini key at /admin."
            : "Coaching is not set up yet. Add a Groq key at /admin.",
      },
      503
    );
  }

  const limit = clampInt(await getSetting(env, "coach_daily_limit")) || COACH_DAILY_LIMIT;
  const day = new Date().toISOString().slice(0, 10);
  const usage = await env.DB.prepare(
    "SELECT calls FROM coach_usage WHERE handle = ? AND day = ?"
  )
    .bind(handle, day)
    .first();
  const used = usage ? usage.calls : 0;
  if (used >= limit) {
    return json({ error: "quota_exceeded", used, limit, resets: "00:00 UTC" }, 429);
  }

  const frames = sanitizeFrames(body.frames);
  const facts =
    sessionFacts(session) +
    (frames.length
      ? `\nStills attached, in this order: ${frames.map((f) => f.position).join(", ")}.`
      : "");

  // Images need a vision model, whatever the text model is set to.
  const visionModel = provider === "gemini" ? GEMINI_VISION_MODEL : GROQ_VISION_MODEL;
  const activeModel = frames.length ? visionModel : model;
  let tips = [];

  const first = await askForTips(apiKey, activeModel, facts, frames, false);
  if (first.tips) {
    tips = first.tips;
  } else if (first.status === 429) {
    // The vision model meters input tokens per minute; retrying now only deepens it.
    return json(
      {
        error: "busy",
        message: "Coaching is busy right now — the vision model is rate limited. Try again in a minute.",
      },
      429
    );
  } else if (first.error === "upstream") {
    return json({ error: "upstream", status: first.status, detail: first.detail }, 502);
  } else {
    return json({ error: first.error || "upstream_unreachable" }, 502);
  }

  // One stricter retry rather than shipping advice that ignores the measurements.
  if (!isSpecific(tips) && !frames.length) {
    const second = await askForTips(apiKey, activeModel, facts, [], true);
    if (second.tips && isSpecific(second.tips)) tips = second.tips;
  }

  // Last resort: the text model on the measurements alone still beats an error screen.
  if (!isSpecific(tips)) {
    const third = await askForTips(apiKey, model, facts, [], true);
    if (third.tips && isSpecific(third.tips)) tips = third.tips;
  }

  if (!isSpecific(tips)) return json({ error: "no_tips" }, 502);

  await env.DB.prepare(
    "INSERT INTO coach_usage (handle, day, calls) VALUES (?, ?, 1) ON CONFLICT(handle, day) DO UPDATE SET calls = calls + 1"
  )
    .bind(handle, day)
    .run();

  return json({
    tips,
    quota: { used: used + 1, limit },
    saw: frames.length,
  });
}

function sanitizeSession(raw) {
  if (!Array.isArray(raw) || raw.length === 0 || raw.length > 40) return null;
  const clean = [];
  for (const entry of raw) {
    if (!entry || typeof entry !== "object") return null;
    const position = String(entry.position || "").toLowerCase().trim();
    if (!/^[a-z ]{3,24}$/.test(position)) return null;
    const seconds = Number(entry.seconds);
    if (!Number.isFinite(seconds) || seconds < 0 || seconds > 3600) return null;
    const confidence = Number(entry.confidence ?? 0);
    clean.push({
      position,
      seconds: Math.round(seconds),
      confidence: Math.min(1, Math.max(0, Number.isFinite(confidence) ? confidence : 0)),
    });
  }
  return clean;
}

/** Turns a session into the concrete numbers the model is required to quote. */
function sessionFacts(session) {
  const total = session.reduce((sum, entry) => sum + entry.seconds, 0);
  const grouped = new Map();

  for (const entry of session) {
    const current = grouped.get(entry.position) || { count: 0, seconds: 0, min: Infinity, max: 0 };
    current.count += 1;
    current.seconds += entry.seconds;
    current.min = Math.min(current.min, entry.seconds);
    current.max = Math.max(current.max, entry.seconds);
    grouped.set(entry.position, current);
  }

  const lines = [];
  for (const [position, data] of grouped) {
    const average = Math.round(data.seconds / data.count);
    const [low, high] = PACE_NORMS[position] || [3, 15];
    const verdict =
      average < low
        ? "shorter than usual"
        : average > high
          ? "longer than usual"
          : "steady";
    lines.push(
      `${position}: held ${data.count} time(s), ${data.seconds}s total, average ${average}s ` +
        `(shortest ${data.min}s, longest ${data.max}s) — ${verdict} against ${low}-${high}s`
    );
  }

  const outliers = [];
  for (const [position, data] of grouped) {
    const average = Math.round(data.seconds / data.count);
    const [low, high] = PACE_NORMS[position] || [3, 15];
    if (average < low) outliers.push(`${position} is too quick`);
    else if (average > high) outliers.push(`${position} is too long`);
  }

  const sequence = session.map((entry) => `${entry.position} ${entry.seconds}s`).join(" → ");
  const confidence = Math.round(
    (session.reduce((sum, entry) => sum + entry.confidence, 0) / session.length) * 100
  );

  return [
    `Measured prayer session: ${total}s across ${session.length} posture changes.`,
    ...lines,
    `Order: ${sequence}`,
    `Focus for the advice: ${outliers.length ? outliers.join(", ") : "all postures are in range"}.`,
    `Detector confidence: ${confidence}%.`,
  ].join("\n");
}

/** One tip that names a posture, quotes its seconds and says what to change. */
function quotesTimings(tip) {
  return (
    /\d/.test(tip) &&
    /qiyam|ruku|sujud|jalsa|standing|sitting|posture/i.test(tip) &&
    new RegExp(ADVICE_WORDS, "i").test(tip) &&
    // A bare measurement list is not advice.
    tip.trim().split(/\s+/).length >= 6
  );
}

/**
 * Two of the three tips have to quote the measured seconds; the third may be a
 * plain suggestion. Requiring all three dropped good answers over one vague line.
 */
function isSpecific(tips) {
  return tips.filter(quotesTimings).length >= 2;
}

function sanitizeFrames(raw) {
  if (!Array.isArray(raw)) return [];
  const clean = [];
  for (const item of raw.slice(0, MAX_FRAMES)) {
    if (!item || typeof item !== "object") continue;
    const image = String(item.image || "");
    if (image.length < 100 || image.length > MAX_FRAME_CHARS) continue;
    if (!/^[A-Za-z0-9+/=]+$/.test(image)) continue;
    const position = String(item.position || "").toLowerCase().trim();
    if (!HANDLE_RE.test(position)) continue;
    clean.push({ position, image });
  }
  return clean;
}

async function askForTips(apiKey, model, facts, frames, repair) {
  const isGemini = coachProvider(model) === "gemini";
  let response;
  try {
    response = await fetch(isGemini ? GEMINI_URL : GROQ_URL, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${apiKey}`,
      },
      body: JSON.stringify({
        model,
        temperature: repair ? 0.2 : 0.4,
        // Vision answers run longer; the earlier 700 cut the JSON off mid-string.
        // Gemini spends part of this budget thinking, so give it more room.
        max_tokens: isGemini ? 1600 : frames.length ? 1400 : 700,
        // Both providers reason before answering; keep the thinking short so the
        // tokens are spent on the tips themselves.
        reasoning_effort: "low",
        messages: [
          {
            role: "system",
            content: repair
              ? COACH_REPAIR_PROMPT
              : frames.length
                ? `${COACH_SYSTEM_PROMPT} ${COACH_VISION_PROMPT}`
                : COACH_SYSTEM_PROMPT,
          },
          {
            role: "user",
            content: frames.length
              ? [
                  { type: "text", text: facts },
                  ...frames.map((frame) => ({
                    type: "image_url",
                    image_url: { url: `data:image/jpeg;base64,${frame.image}` },
                  })),
                ]
              : facts,
          },
        ],
      }),
    });
  } catch {
    return { error: "upstream_unreachable" };
  }

  if (!response.ok) {
    const detail = (await response.text().catch(() => "")).slice(0, 200);
    return { error: "upstream", status: response.status, detail };
  }

  const payload = await response.json();
  const message = payload?.choices?.[0]?.message || {};
  return { tips: parseTips(message.content || message.reasoning || "") };
}

function parseTips(raw) {
  let text = String(raw || "").trim().replace(/^```(?:json)?/i, "").replace(/```$/, "").trim();

  // Work inside the array if the model wrapped it in prose.
  const start = text.indexOf("[");
  const end = text.lastIndexOf("]");
  if (start >= 0 && end > start) text = text.slice(start, end + 1);

  try {
    const parsed = JSON.parse(text);
    if (Array.isArray(parsed)) return normalizeTips(parsed);
  } catch {
    // Truncated output: recover the complete quoted strings and drop the stump.
  }

  const quoted = [...text.matchAll(/"((?:[^"\\]|\\.){12,})"/g)].map((match) => match[1]);
  return normalizeTips(quoted);
}

function normalizeTips(list) {
  return list
    .map((tip) => String(tip).replace(/\\n/g, " ").replace(/\s+/g, " ").trim())
    .map((tip) => tip.replace(/^[\[\]",]+|[",\[\]]+$/g, "").trim())
    .filter((tip) => tip.length > 12 && /[a-z]/i.test(tip))
    .slice(0, COACH_MAX_TIPS)
    .map((tip) => (tip.length > 200 ? `${tip.slice(0, 197).trimEnd()}…` : tip));
}

/* ------------------------------------------------------------------ admin */

const ADMIN_STYLES = `
  form { text-align: left; margin-top: 18px; }
  label { display: block; font-size: 12px; color: #9aa7c0; margin: 14px 0 6px; }
  input[type=password], input[type=text], input[type=number], select {
    width: 100%; padding: 11px 13px; border-radius: 12px; font-size: 14px;
    background: rgba(248,246,241,.07); color: #f8f6f1;
    border: 1px solid rgba(248,246,241,.16);
  }
  input[type=submit] {
    margin-top: 18px; width: 100%; padding: 12px; border: 0; border-radius: 12px;
    background: #e3c88f; color: #0e1b3d; font-weight: 700; font-size: 14px; cursor: pointer;
  }
  .row { display: flex; align-items: center; gap: 8px; margin-top: 14px; font-size: 12px; color: #9aa7c0; }
  .ok { color: #8fa596; font-weight: 700; }
  .warn { color: #e3c88f; font-weight: 700; }
  table { width: 100%; border-collapse: collapse; margin-top: 12px; font-size: 12px; }
  td { padding: 6px 0; border-bottom: 1px solid rgba(248,246,241,.07); text-align: left; color: #c3c9d6; }
  a { color: #e3c88f; }
`;

async function adminSignature(token) {
  return sha256hex(`${token}:admin-cookie:v1`);
}

async function isAdmin(request, token) {
  const cookie = request.headers.get("cookie") || "";
  const match = cookie.match(/(?:^|;\s*)ps_admin=([^;]+)/);
  if (!match) return false;
  return match[1] === (await adminSignature(token));
}

async function adminRoutes(request, env, url) {
  const token = env.ADMIN_TOKEN || "";
  if (!token) {
    return html(errorPage("Set the ADMIN_TOKEN secret before using this page."), 503);
  }

  if (url.pathname === "/admin/login" && request.method === "POST") {
    const form = await request.formData();
    const password = String(form.get("password") || "");
    if (password !== token) return html(loginPage("Wrong password."), 401);
    const cookie = `${ADMIN_COOKIE}=${await adminSignature(
      token
    )}; Path=/admin; HttpOnly; Secure; SameSite=Strict; Max-Age=86400`;
    return new Response(null, { status: 303, headers: { location: "/admin", "set-cookie": cookie } });
  }

  if (url.pathname === "/admin/logout") {
    return new Response(null, {
      status: 303,
      headers: {
        location: "/admin",
        "set-cookie": `${ADMIN_COOKIE}=; Path=/admin; HttpOnly; Secure; SameSite=Strict; Max-Age=0`,
      },
    });
  }

  if (!(await isAdmin(request, token))) return html(loginPage(""), 401);

  if (url.pathname === "/admin/settings" && request.method === "POST") {
    const form = await request.formData();
    const groqKey = String(form.get("groq_key") || "").trim();
    const clearKey = form.get("clear_key") === "on";
    const geminiKey = String(form.get("gemini_key") || "").trim();
    const clearGemini = form.get("clear_gemini_key") === "on";
    const model = String(form.get("model") || "");
    const limit = clampInt(form.get("daily_limit"));

    if (clearKey) await deleteSetting(env, "groq_api_key");
    else if (groqKey) await setSetting(env, "groq_api_key", groqKey);
    if (clearGemini) await deleteSetting(env, "gemini_api_key");
    else if (geminiKey) await setSetting(env, "gemini_api_key", geminiKey);
    if (COACH_ALLOWED_MODELS.includes(model)) await setSetting(env, "coach_model", model);
    if (limit >= 1 && limit <= 50) await setSetting(env, "coach_daily_limit", String(limit));

    return new Response(null, { status: 303, headers: { location: "/admin?saved=1" } });
  }

  const hasGroq = Boolean((await getSetting(env, "groq_api_key")) || env.GROQ_API_KEY);
  const hasGemini = Boolean((await getSetting(env, "gemini_api_key")) || env.GEMINI_API_KEY);
  const model = (await getSetting(env, "coach_model")) || COACH_ALLOWED_MODELS[0];
  const limit = clampInt(await getSetting(env, "coach_daily_limit")) || COACH_DAILY_LIMIT;
  const usage = await env.DB.prepare(
    "SELECT handle, day, calls FROM coach_usage ORDER BY day DESC, calls DESC LIMIT 10"
  ).all();

  return html(
    adminPage({
      hasGroq,
      hasGemini,
      model,
      limit,
      saved: url.searchParams.has("saved"),
      usage: usage.results || [],
    })
  );
}

function loginPage(message) {
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Admin — Prayer Shield</title>
<style>${STYLES}${ADMIN_STYLES}</style></head>
<body><main class="card">
  <div class="eyebrow">Prayer Shield</div>
  <h1>Admin</h1>
  ${message ? `<p class="empty">${escapeHtml(message)}</p>` : `<p class="empty">Enter the admin password.</p>`}
  <form method="post" action="/admin/login">
    <label for="password">Password</label>
    <input id="password" name="password" type="password" autocomplete="current-password" required>
    <input type="submit" value="Sign in">
  </form>
</main></body></html>`;
}

function adminPage({ hasGroq, hasGemini, model, limit, saved, usage }) {
  const usageRows = usage
    .map(
      (row) =>
        `<tr><td>${escapeHtml(row.handle)}</td><td>${escapeHtml(row.day)}</td><td>${row.calls}</td></tr>`
    )
    .join("");
  const options = (names) =>
    names
      .map((name) => `<option value="${name}"${name === model ? " selected" : ""}>${name}</option>`)
      .join("");
  const modelOptions =
    `<optgroup label="Groq">${options(GROQ_MODELS)}</optgroup>` +
    `<optgroup label="Gemini">${options(GEMINI_MODELS)}</optgroup>`;

  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Admin — Prayer Shield</title>
<style>${STYLES}${ADMIN_STYLES}</style></head>
<body><main class="card">
  <div class="eyebrow">Prayer Shield</div>
  <h1>Coaching settings</h1>
  <p class="empty">The AI key is stored here and used by the Worker. It never goes into the app.</p>

  <p style="margin-top:16px" class="${hasGroq ? "ok" : "warn"}">
    ${hasGroq ? "Groq key configured" : "No Groq key yet — Groq models return not_configured"}
    ${saved ? " · saved" : ""}
  </p>
  <p class="${hasGemini ? "ok" : "warn"}">
    ${hasGemini ? "Gemini key configured" : "No Gemini key yet — Gemini models return not_configured"}
  </p>

  <form method="post" action="/admin/settings">
    <label for="groq_key">Groq API key${hasGroq ? " (leave blank to keep the current one)" : ""}</label>
    <input id="groq_key" name="groq_key" type="password" autocomplete="off" spellcheck="false" placeholder="gsk_…">

    <label for="gemini_key">Gemini API key${hasGemini ? " (leave blank to keep the current one)" : ""}</label>
    <input id="gemini_key" name="gemini_key" type="password" autocomplete="off" spellcheck="false" placeholder="AIza…">

    <label for="model">Model</label>
    <select id="model" name="model">${modelOptions}</select>
    <p style="font-size:11px;color:#9aa7c0;margin-top:6px;text-align:left">
      Stills still go to a vision model of the same provider: qwen/qwen3.8-27b on Groq,
      gemini-3.8-flash on Gemini. Tip shape is unchanged — two of the three must quote the seconds.
    </p>

    <label for="daily_limit">Coaching calls per device per day (1–50)</label>
    <input id="daily_limit" name="daily_limit" type="number" min="1" max="50" value="${limit}">

    <div class="row"><input id="clear_key" name="clear_key" type="checkbox"><label for="clear_key" style="margin:0">Remove the stored Groq key</label></div>
    <div class="row"><input id="clear_gemini_key" name="clear_gemini_key" type="checkbox"><label for="clear_gemini_key" style="margin:0">Remove the stored Gemini key</label></div>

    <input type="submit" value="Save">
  </form>

  <h2 style="font-size:14px;margin-top:26px;text-align:left">Recent coaching use</h2>
  <table>
    ${usageRows || `<tr><td colspan="3" style="color:#9aa7c0">No coaching calls yet.</td></tr>`}
  </table>

  <p style="margin-top:22px"><a href="/admin/logout">Sign out</a></p>
</main></body></html>`;
}

function errorPage(message) {
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Admin — Prayer Shield</title>
<style>${STYLES}${ADMIN_STYLES}</style></head>
<body><main class="card">
  <div class="eyebrow">Prayer Shield</div>
  <h1>Admin unavailable</h1>
  <p class="empty">${escapeHtml(message)}</p>
</main></body></html>`;
}
