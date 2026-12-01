import test from "node:test";
import assert from "node:assert/strict";
import { handle, deeplTarget, deeplSource, chunkText } from "../src/index.js";

const post = (body, headers = {}) =>
  new Request("https://w.example/v1/translate", {
    method: "POST",
    headers: { "content-type": "application/json", ...headers },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });

function mockFetch(handler) {
  const calls = [];
  const f = async (url, init) => {
    calls.push({ url, init, body: init && init.body ? JSON.parse(init.body) : null });
    return handler(url, init);
  };
  f.calls = calls;
  return f;
}
const ok = (obj) => new Response(JSON.stringify(obj), { status: 200, headers: { "content-type": "application/json" } });

test("deepl: free host, mapping and detected language", async () => {
  const f = mockFetch(() => ok({ translations: [{ detected_source_language: "EL", text: "Good morning" }] }));
  const res = await handle(post({ text: "Καλημέρα", source: "auto", target: "en" }), { DEEPL_API_KEY: "k:fx" }, f);
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { translatedText: "Good morning", detectedSource: "el", provider: "deepl" });
  assert.equal(f.calls[0].url, "https://api-free.deepl.com/v2/translate");
  assert.equal(f.calls[0].init.headers.Authorization, "DeepL-Auth-Key k:fx");
  assert.equal(f.calls[0].body.target_lang, "EN-US");
  assert.equal(f.calls[0].body.source_lang, undefined);
});

test("deepl: pro host and explicit source", async () => {
  const f = mockFetch(() => ok({ translations: [{ detected_source_language: "DE", text: "Hallo" }] }));
  await handle(post({ text: "Hello", source: "en", target: "de" }), { DEEPL_API_KEY: "pro" }, f);
  assert.equal(f.calls[0].url, "https://api.deepl.com/v2/translate");
  assert.equal(f.calls[0].body.source_lang, "EN");
  assert.equal(f.calls[0].body.target_lang, "DE");
});

test("code mappings", () => {
  assert.equal(deeplTarget("pt"), "PT-PT");
  assert.equal(deeplTarget("zh"), "ZH-HANS");
  assert.equal(deeplTarget("no"), "NB");
  assert.equal(deeplSource("no"), "NB");
});

test("google provider", async () => {
  const f = mockFetch(() => ok({ data: { translations: [{ translatedText: "Γεια", detectedSourceLanguage: "en" }] } }));
  const res = await handle(post({ text: "Hi", source: "auto", target: "el" }), { PROVIDER: "google", GOOGLE_API_KEY: "g" }, f);
  const j = await res.json();
  assert.equal(j.translatedText, "Γεια");
  assert.equal(j.detectedSource, "en");
  assert.equal(j.provider, "google");
  assert.match(f.calls[0].url, /translation\.googleapis\.com.*key=g/);
  assert.equal(f.calls[0].body.format, "text");
});

test("libre provider", async () => {
  const f = mockFetch(() => ok({ translatedText: "Hola", detectedLanguage: { language: "en", confidence: 90 } }));
  const res = await handle(post({ text: "Hello", target: "es" }), { PROVIDER: "libre", LIBRE_URL: "https://lt.example/" }, f);
  const j = await res.json();
  assert.equal(j.translatedText, "Hola");
  assert.equal(f.calls[0].url, "https://lt.example/translate");
});

test("app token required when configured", async () => {
  const env = { DEEPL_API_KEY: "k", APP_TOKEN: "s3cret" };
  const f = mockFetch(() => ok({ translations: [{ text: "x" }] }));
  assert.equal((await handle(post({ text: "a", target: "en" }), env, f)).status, 401);
  assert.equal((await handle(post({ text: "a", target: "en" }, { "x-app-token": "wrong" }), env, f)).status, 401);
  assert.equal((await handle(post({ text: "a", target: "en" }, { "x-app-token": "s3cret" }), env, f)).status, 200);
});

test("validation errors", async () => {
  const env = { DEEPL_API_KEY: "k" };
  const f = mockFetch(() => ok({}));
  assert.equal((await handle(post("{bad json"), env, f)).status, 400);
  assert.equal((await handle(post({ text: "a" }), env, f)).status, 400);
  assert.equal((await handle(post({ text: "a", target: "english!" }), env, f)).status, 400);
  assert.equal((await handle(post({ text: "x".repeat(5001), target: "en" }), env, f)).status, 413);
  assert.equal(f.calls.length, 0);
});

test("upstream errors are mapped", async () => {
  const env = { DEEPL_API_KEY: "k" };
  const r403 = await handle(post({ text: "a", target: "en" }), env, mockFetch(() => new Response("no", { status: 403 })));
  assert.equal(r403.status, 502);
  assert.equal((await r403.json()).code, "PROVIDER_AUTH");
  const r456 = await handle(post({ text: "a", target: "en" }), env, mockFetch(() => new Response("q", { status: 456 })));
  assert.equal(r456.status, 429);
  const rNet = await handle(post({ text: "a", target: "en" }), env, mockFetch(() => { throw new TypeError("network"); }));
  assert.equal(rNet.status, 502);
});

test("fallback provider on unsupported language", async () => {
  const env = { DEEPL_API_KEY: "k", FALLBACK_PROVIDER: "google", GOOGLE_API_KEY: "g" };
  const f = mockFetch((url) =>
    url.includes("deepl") ? new Response("target_lang not supported", { status: 400 })
      : ok({ data: { translations: [{ translatedText: "Habari", detectedSourceLanguage: "en" }] } }));
  const res = await handle(post({ text: "Hello", target: "sw" }), env, f);
  const j = await res.json();
  assert.equal(res.status, 200);
  assert.equal(j.provider, "google");
  assert.equal(j.translatedText, "Habari");
});

test("health endpoint", async () => {
  const get = (h = {}) => new Request("https://w.example/v1/health", { headers: h });
  const r = await handle(get(), { DEEPL_API_KEY: "k" });
  assert.equal(r.status, 200);
  assert.equal((await r.json()).provider, "deepl");
  assert.equal((await handle(get(), { PROVIDER: "deepl" })).status, 500);
  assert.equal((await (await handle(get(), {})).json()).provider, "mymemory");
  assert.equal((await handle(get(), { DEEPL_API_KEY: "k", APP_TOKEN: "t" })).status, 401);
});

test("unknown route", async () => {
  const r = await handle(new Request("https://w.example/nope"), { DEEPL_API_KEY: "k" });
  assert.equal(r.status, 404);
});

test("mymemory: no key needed, explicit source, chunking", async () => {
  const f = mockFetch((url) => {
    const q = new URL(url).searchParams.get("q");
    return ok({ responseStatus: 200, responseData: { translatedText: `[${q.length}]` } });
  });
  const long = "Αυτή είναι μια πρόταση. ".repeat(40); // > 500 bytes
  const res = await handle(post({ text: long, source: "el", target: "en" }), { MYMEMORY_EMAIL: "a@b.c" }, f);
  const j = await res.json();
  assert.equal(res.status, 200);
  assert.equal(j.provider, "mymemory");
  assert.ok(f.calls.length > 1);
  for (const c of f.calls) {
    const u = new URL(c.url);
    assert.equal(u.searchParams.get("langpair"), "el|en");
    assert.equal(u.searchParams.get("de"), "a@b.c");
    assert.ok(new TextEncoder().encode(u.searchParams.get("q")).length <= 500);
  }
});

test("mymemory: auto source rejected, quota mapped", async () => {
  const r1 = await handle(post({ text: "hi", source: "auto", target: "el" }), {}, mockFetch(() => ok({})));
  assert.equal(r1.status, 400);
  const q = mockFetch(() => ok({ responseStatus: 429, responseData: { translatedText: "MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY" } }));
  const r2 = await handle(post({ text: "hi", source: "en", target: "el" }), {}, q);
  assert.equal(r2.status, 429);
});

test("chunkText keeps all text", () => {
  const t = "Hello world. ".repeat(100) + "Καλημέρα σας! ".repeat(50);
  const parts = chunkText(t, 200);
  assert.equal(parts.join(""), t);
  for (const p of parts) assert.ok(new TextEncoder().encode(p).length <= 200);
});
