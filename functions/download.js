// Cloudflare Pages Function: /download
// Resolves the newest release's APK server-side and redirects straight to the
// file, so the browser downloads it instead of landing on a releases page.
// arm64-v8a is the default; ?abi=armeabi-v7a serves the 32-bit build.
// The GitHub API is called from the edge, never from the visitor's browser.

const REPO = "Sadab-Munshi/Maun";
const API = `https://api.github.com/repos/${REPO}/releases/latest`;
const CACHE_KEY = "https://maun.landing.internal/latest-release.json";
const TTL = 300; // seconds

async function latestRelease() {
  const cache = caches.default;
  const hit = await cache.match(CACHE_KEY);
  if (hit) return hit.json();
  const res = await fetch(API, {
    headers: { "User-Agent": "maun-landing-page", Accept: "application/vnd.github+json" },
  });
  if (!res.ok) return null;
  const data = await res.json();
  await cache.put(
    CACHE_KEY,
    new Response(JSON.stringify(data), {
      headers: { "Content-Type": "application/json", "Cache-Control": `public, max-age=${TTL}` },
    }),
  );
  return data;
}

export async function onRequest(context) {
  const url = new URL(context.request.url);
  const wanted = url.searchParams.get("abi") === "armeabi-v7a" ? "armeabi-v7a" : "arm64-v8a";
  const release = await latestRelease();
  const assets = (release && release.assets) || [];
  const asset = assets.find((a) => a.name.includes(wanted)) || assets.find((a) => a.name.includes("arm64-v8a"));
  const target = asset ? asset.browser_download_url : `https://github.com/${REPO}/releases/latest`;
  return new Response(null, {
    status: 302,
    headers: { Location: target, "Cache-Control": "no-store" },
  });
}
