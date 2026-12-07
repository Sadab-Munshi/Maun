// Cloudflare Pages Function: /releases
// Renders every published release on this site, each with a direct arm64
// download (and a quiet 32-bit link). The GitHub API is read server-side and
// cached at the edge; the visitor's browser only ever talks to this domain.

const REPO = "Sadab-Munshi/Maun";
const API = `https://api.github.com/repos/${REPO}/releases?per_page=30`;
const CACHE_KEY = "https://maun.landing.internal/releases.json";
const TTL = 300;

async function releases() {
  const cache = caches.default;
  const hit = await cache.match(CACHE_KEY);
  if (hit) return hit.json();
  const res = await fetch(API, {
    headers: { "User-Agent": "maun-landing-page", Accept: "application/vnd.github+json" },
  });
  if (!res.ok) return [];
  const data = await res.json();
  await cache.put(
    CACHE_KEY,
    new Response(JSON.stringify(data), {
      headers: { "Content-Type": "application/json", "Cache-Control": `public, max-age=${TTL}` },
    }),
  );
  return data;
}

function esc(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}
function mb(bytes) {
  return (bytes / 1024 / 1024).toFixed(1) + " MB";
}
function day(iso) {
  try {
    return new Date(iso).toLocaleDateString("en-GB", { day: "numeric", month: "short", year: "numeric" });
  } catch {
    return "";
  }
}

function row(r, isLatest) {
  const assets = r.assets || [];
  const arm64 = assets.find((a) => a.name.includes("arm64-v8a"));
  const arm32 = assets.find((a) => a.name.includes("armeabi-v7a"));
  const name = esc(r.name || r.tag_name || "Release");
  const date = day(r.published_at);
  const size = arm64 ? mb(arm64.size) : "";
  const dl = arm64
    ? `<a class="btn btn-small" href="${esc(arm64.browser_download_url)}">Download</a>`
    : `<span class="release-none">No APK</span>`;
  const other = arm32
    ? `<a class="release-other" href="${esc(arm32.browser_download_url)}">32-bit</a>`
    : "";
  return `<li class="release-row${isLatest ? " latest" : ""}">
    <div class="release-info">
      <span class="release-name">${name}${isLatest ? '<span class="release-tag">Latest</span>' : ""}</span>
      <span class="release-meta">${esc(date)}${size ? " · " + esc(size) : ""}</span>
    </div>
    <div class="release-actions">${other}${dl}</div>
  </li>`;
}

export async function onRequest() {
  const list = await releases();
  const published = list.filter((r) => !r.draft && !r.prerelease);
  const items = published.length
    ? published.map((r, i) => row(r, i === 0)).join("")
    : `<li class="release-row"><div class="release-info"><span class="release-name">Releases are unavailable right now.</span><span class="release-meta">Please try again in a moment.</span></div></li>`;
  const html = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Releases — Maun</title>
<meta name="description" content="Every Maun release, with a direct download.">
<meta name="color-scheme" content="light dark">
<meta name="theme-color" content="#F7F4EE" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#0F1513" media="(prefers-color-scheme: dark)">
<link rel="icon" href="/assets/favicon.svg" type="image/svg+xml">
<link rel="stylesheet" href="/styles.css">
</head>
<body>
<header class="site-head">
  <div class="wrap head-row">
    <a class="brand" href="/" aria-label="Maun home"><img src="/assets/logo.svg" alt="" width="36" height="36"><span>Maun</span></a>
    <div class="head-actions"><a class="btn btn-small" href="/download">Download latest</a></div>
  </div>
</header>
<main id="main">
  <section class="section">
    <div class="wrap narrow">
      <h2>Releases</h2>
      <p class="section-lead">Every version, newest first. The default download fits almost every phone; the 32-bit link is only for very old devices.</p>
      <ul class="release-list">${items}</ul>
      <p class="fine"><a href="/">← Back to Maun</a></p>
    </div>
  </section>
</main>
<footer class="site-foot">
  <div class="wrap foot-base">
    <span>© 2026 Maun contributors · AGPL-3.0</span>
    <span>This page sets no cookies and loads nothing from third parties.</span>
  </div>
</footer>
</body>
</html>`;
  return new Response(html, {
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": `public, max-age=${TTL}`,
      "Content-Security-Policy": "default-src 'none'; style-src 'self'; img-src 'self' data:; font-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
      "X-Content-Type-Options": "nosniff",
      "Referrer-Policy": "no-referrer",
    },
  });
}
