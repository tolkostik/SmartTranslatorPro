/**
 * Smart Translator Pro – backend (Cloudflare Worker).
 *
 * Κρατά το κλειδί του παρόχου μετάφρασης ΜΟΝΟ στον server (Cloudflare secrets).
 * Η εφαρμογή Android στέλνει μόνο το προαιρετικό APP_TOKEN.
 *
 * Μεταβλητές περιβάλλοντος:
 *   PROVIDER           "deepl" | "google" | "libre" | "mymemory"
 *                      (αν λείπει: όποιος έχει κλειδί, αλλιώς mymemory που δεν θέλει κλειδί)
 *   MYMEMORY_EMAIL     προαιρετικό email για MyMemory (όριο 50.000 αντί 5.000 χαρακτήρες/ημέρα)
 *   DEEPL_API_KEY      κλειδί DeepL (τα δωρεάν τελειώνουν σε ":fx")
 *   GOOGLE_API_KEY     κλειδί Google Cloud Translation (v2)
 *   LIBRE_URL          π.χ. https://libretranslate.com
 *   LIBRE_API_KEY      προαιρετικό κλειδί LibreTranslate
 *   FALLBACK_PROVIDER  προαιρετικός 2ος πάροχος όταν ο 1ος δεν υποστηρίζει μια γλώσσα
 *   APP_TOKEN          αν οριστεί, κάθε αίτημα πρέπει να έχει header X-App-Token με αυτή την τιμή
 */

export const VERSION = "1.0.0";
export const MAX_CHARS = 5000;
const LANG_RE = /^[a-z]{2,3}(-[A-Za-z]{2,4})?$/;

export class HttpError extends Error {
  constructor(status, code, message) {
    super(message || code);
    this.status = status;
    this.code = code;
  }
}

function json(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
    },
  });
}

/** Σύγκριση σταθερού χρόνου για το token. */
function safeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const ea = new TextEncoder().encode(a);
  const eb = new TextEncoder().encode(b);
  let diff = ea.length ^ eb.length;
  for (let i = 0; i < Math.max(ea.length, eb.length); i++) diff |= (ea[i] || 0) ^ (eb[i] || 0);
  return diff === 0;
}

// ---------------------------------------------------------------- Πάροχοι

/** Αντιστοίχιση κωδικών ML Kit → DeepL. */
export function deeplTarget(code) {
  const c = code.toLowerCase();
  if (c === "en") return "EN-US";
  if (c === "pt") return "PT-PT";
  if (c === "zh") return "ZH-HANS";
  if (c === "no") return "NB";
  return c.toUpperCase();
}
export function deeplSource(code) {
  const c = code.toLowerCase().split("-")[0];
  return c === "no" ? "NB" : c.toUpperCase();
}
function fromProviderCode(code) {
  if (!code) return null;
  let c = String(code).toLowerCase().split(/[-_]/)[0];
  if (c === "nb" || c === "nn") c = "no";
  if (c === "iw") c = "he";
  if (c === "fil") c = "tl";
  return c;
}

async function upstreamError(res, provider) {
  let detail = "";
  try { detail = (await res.text()).slice(0, 300); } catch (_) {}
  if (res.status === 401 || res.status === 403) throw new HttpError(502, "PROVIDER_AUTH", `${provider}: invalid API key`);
  if (res.status === 429 || res.status === 456) throw new HttpError(429, "QUOTA", `${provider}: quota exceeded`);
  if (res.status === 400) throw new HttpError(400, "UNSUPPORTED", `${provider}: ${detail || "bad request"}`);
  throw new HttpError(502, "PROVIDER_ERROR", `${provider}: HTTP ${res.status}`);
}

/** Κόβει το κείμενο σε κομμάτια ≤ maxBytes (UTF-8), κατά προτίμηση σε τέλος πρότασης/γραμμής/κενό. */
export function chunkText(text, maxBytes = 450) {
  const enc = new TextEncoder();
  const bytes = (t) => enc.encode(t).length;
  const out = [];
  let rest = text;
  while (bytes(rest) > maxBytes) {
    let cut = 0, lo = 0, hi = rest.length;
    while (lo < hi) { // μεγαλύτερο πρόθεμα που χωρά
      const mid = Math.ceil((lo + hi) / 2);
      if (bytes(rest.slice(0, mid)) <= maxBytes) lo = mid; else hi = mid - 1;
    }
    cut = lo;
    const head = rest.slice(0, cut);
    const m = Math.max(head.lastIndexOf("\n"), head.search(/[.!?;。！？][^.!?;。！？]*$/) >= 0 ? head.search(/[.!?;。！？][^.!?;。！？]*$/) + 1 : -1);
    let at = m > cut * 0.4 ? m : head.lastIndexOf(" ");
    if (at <= 0) at = cut;
    out.push(rest.slice(0, at));
    rest = rest.slice(at);
  }
  if (rest.length) out.push(rest);
  return out;
}

export const providers = {
  async deepl({ text, source, target }, env, fetchImpl) {
    const key = env.DEEPL_API_KEY;
    if (!key) throw new HttpError(500, "PROVIDER_NOT_CONFIGURED", "DEEPL_API_KEY missing");
    const host = key.endsWith(":fx") ? "https://api-free.deepl.com" : "https://api.deepl.com";
    const body = { text: [text], target_lang: deeplTarget(target) };
    if (source !== "auto") body.source_lang = deeplSource(source);
    const res = await fetchImpl(`${host}/v2/translate`, {
      method: "POST",
      headers: { "Authorization": `DeepL-Auth-Key ${key}`, "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    if (!res.ok) await upstreamError(res, "deepl");
    const data = await res.json();
    const t = data.translations && data.translations[0];
    if (!t || typeof t.text !== "string") throw new HttpError(502, "PROVIDER_ERROR", "deepl: bad response");
    return { translatedText: t.text, detectedSource: fromProviderCode(t.detected_source_language) };
  },

  async google({ text, source, target }, env, fetchImpl) {
    const key = env.GOOGLE_API_KEY;
    if (!key) throw new HttpError(500, "PROVIDER_NOT_CONFIGURED", "GOOGLE_API_KEY missing");
    const map = (c) => (c === "zh" ? "zh-CN" : c);
    const body = { q: text, target: map(target), format: "text" };
    if (source !== "auto") body.source = map(source);
    const res = await fetchImpl(`https://translation.googleapis.com/language/translate/v2?key=${encodeURIComponent(key)}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    if (!res.ok) await upstreamError(res, "google");
    const data = await res.json();
    const t = data.data && data.data.translations && data.data.translations[0];
    if (!t || typeof t.translatedText !== "string") throw new HttpError(502, "PROVIDER_ERROR", "google: bad response");
    return { translatedText: t.translatedText, detectedSource: fromProviderCode(t.detectedSourceLanguage) || (source !== "auto" ? source : null) };
  },

  /** MyMemory (translated.net): δωρεάν, χωρίς κλειδί· θέλει γνωστή γλώσσα πηγής και ≤500 bytes ανά αίτημα. */
  async mymemory({ text, source, target }, env, fetchImpl) {
    if (source === "auto") throw new HttpError(400, "UNSUPPORTED", "mymemory: source language required");
    const map = (c) => (c === "zh" ? "zh-CN" : c);
    const parts = chunkText(text);
    const done = [];
    for (const part of parts) {
      if (!part.trim()) { done.push(part); continue; }
      const lead = part.match(/^\s*/)[0], trail = part.match(/\s*$/)[0];
      const u = new URL("https://api.mymemory.translated.net/get");
      u.searchParams.set("q", part.trim());
      u.searchParams.set("langpair", `${map(source)}|${map(target)}`);
      if (env.MYMEMORY_EMAIL) u.searchParams.set("de", env.MYMEMORY_EMAIL);
      if (env.MYMEMORY_KEY) u.searchParams.set("key", env.MYMEMORY_KEY);
      const res = await fetchImpl(u.toString(), { method: "GET" });
      if (!res.ok) await upstreamError(res, "mymemory");
      const data = await res.json();
      const status = Number(data.responseStatus);
      const t = data.responseData && data.responseData.translatedText;
      if (status === 429 || data.quotaFinished === true || /USED ALL AVAILABLE|QUOTA/i.test(String(t || data.responseDetails || ""))) {
        throw new HttpError(429, "QUOTA", "mymemory: daily quota exceeded");
      }
      if (status !== 200 || typeof t !== "string") {
        throw new HttpError(400, "UNSUPPORTED", `mymemory: ${data.responseDetails || "status " + data.responseStatus}`);
      }
      done.push(lead + t + trail);
    }
    return { translatedText: done.join(""), detectedSource: source };
  },

  async libre({ text, source, target }, env, fetchImpl) {
    const base = (env.LIBRE_URL || "").replace(/\/+$/, "");
    if (!base) throw new HttpError(500, "PROVIDER_NOT_CONFIGURED", "LIBRE_URL missing");
    const body = { q: text, source, target, format: "text" };
    if (env.LIBRE_API_KEY) body.api_key = env.LIBRE_API_KEY;
    const res = await fetchImpl(`${base}/translate`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    if (!res.ok) await upstreamError(res, "libre");
    const data = await res.json();
    if (typeof data.translatedText !== "string") throw new HttpError(502, "PROVIDER_ERROR", "libre: bad response");
    const det = data.detectedLanguage && data.detectedLanguage.language;
    return { translatedText: data.translatedText, detectedSource: fromProviderCode(det) || (source !== "auto" ? source : null) };
  },
};

function providerName(env) {
  if (env.PROVIDER) return env.PROVIDER.toLowerCase();
  if (env.DEEPL_API_KEY) return "deepl";
  if (env.GOOGLE_API_KEY) return "google";
  if (env.LIBRE_URL) return "libre";
  return "mymemory";
}

function isConfigured(name, env) {
  if (name === "deepl") return !!env.DEEPL_API_KEY;
  if (name === "google") return !!env.GOOGLE_API_KEY;
  if (name === "libre") return !!env.LIBRE_URL;
  if (name === "mymemory") return true;
  return false;
}

export async function translate(req, env, fetchImpl = fetch) {
  const primary = providerName(env);
  if (!providers[primary]) throw new HttpError(500, "PROVIDER_NOT_CONFIGURED", `unknown provider ${primary}`);
  try {
    const r = await providers[primary](req, env, fetchImpl);
    return { ...r, provider: primary };
  } catch (e) {
    const fb = (env.FALLBACK_PROVIDER || "").toLowerCase();
    if (e instanceof HttpError && e.code === "UNSUPPORTED" && fb && fb !== primary && providers[fb] && isConfigured(fb, env)) {
      const r = await providers[fb](req, env, fetchImpl);
      return { ...r, provider: fb };
    }
    throw e;
  }
}

// ---------------------------------------------------------------- HTTP

export async function handle(request, env, fetchImpl = fetch) {
  const url = new URL(request.url);
  try {
    if (env.APP_TOKEN && !safeEqual(request.headers.get("x-app-token") || "", env.APP_TOKEN)) {
      throw new HttpError(401, "UNAUTHORIZED", "invalid app token");
    }

    if (url.pathname === "/v1/health" && request.method === "GET") {
      const name = providerName(env);
      const ok = !!providers[name] && isConfigured(name, env);
      return json(ok ? 200 : 500, { ok, provider: name, version: VERSION, ...(ok ? {} : { error: "provider not configured" }) });
    }

    if (url.pathname === "/v1/translate") {
      if (request.method !== "POST") throw new HttpError(405, "METHOD", "use POST");
      let body;
      try { body = await request.json(); } catch (_) { throw new HttpError(400, "BAD_JSON", "invalid JSON"); }
      const text = typeof body.text === "string" ? body.text : null;
      const source = typeof body.source === "string" ? body.source : "auto";
      const target = typeof body.target === "string" ? body.target : null;
      if (text === null || !target) throw new HttpError(400, "BAD_REQUEST", "text and target are required");
      if (text.length > MAX_CHARS) throw new HttpError(413, "TOO_LONG", `max ${MAX_CHARS} chars`);
      if (!LANG_RE.test(target) || (source !== "auto" && !LANG_RE.test(source))) throw new HttpError(400, "BAD_LANG", "invalid language code");
      if (text.trim() === "") return json(200, { translatedText: "", detectedSource: null, provider: providerName(env) });
      const r = await translate({ text, source, target }, env, fetchImpl);
      return json(200, r);
    }

    throw new HttpError(404, "NOT_FOUND", "not found");
  } catch (e) {
    if (e instanceof HttpError) return json(e.status, { error: e.message, code: e.code });
    return json(502, { error: "upstream failure", code: "PROVIDER_ERROR" });
  }
}

export default {
  async fetch(request, env) {
    return handle(request, env);
  },
};
