# The Maun landing page

A single page that introduces Maun and downloads the signed APK directly.
Plain HTML and CSS for the page itself — **no JavaScript, no build step, no
web fonts, no third-party requests in the visitor's browser** — plus two small
Cloudflare Pages Functions that resolve downloads server-side.

The palette and the logo are the app's own (`android/.../ui/Theme.kt` and
`res/drawable/ic_launcher_foreground.xml`), in light and dark.

## How downloads work

| Route | What it does |
|---|---|
| `/download` | Pages Function (`functions/download.js`): looks up the newest release server-side and **302-redirects straight to the arm64 APK file**, so pressing Download starts the download immediately. `?abi=armeabi-v7a` serves the 32-bit build. |
| `/releases` | Pages Function (`functions/releases.js`): renders **every published release on this site** — name, date, size, a direct arm64 Download button and a quiet 32-bit link. No GitHub page is ever shown to the visitor. |
| `/source` | Plain redirect to the source repository (the only outward project link). |

Both functions call the GitHub API **from Cloudflare's edge**, cache the answer
for 5 minutes (`caches.default`), and never expose the API to the browser. The
page never hard-codes a version number, so it does not drift when a release
ships.

## Deploy on Cloudflare Pages

The Functions live in `/functions` at the **repository root**, next to
`site/`. Cloudflare only picks them up when the deploy is made **from the repo
root** — uploading the `site/` folder alone would drop `/download` and
`/releases`.

**From the repository (recommended):**

1. Cloudflare dashboard → **Workers & Pages → Create → Pages → Connect to Git**.
2. Pick `Sadab-Munshi/Maun`.
3. Build settings:
   - **Build command:** *(leave empty)*
   - **Build output directory:** `site`
   - **Root directory:** *(leave empty — the repo root)*
4. Deploy. Cloudflare finds `functions/` automatically. Every push to `main`
   redeploys.

**Or with Wrangler, from a checkout (also repo root):**

```sh
npx wrangler pages deploy site --project-name maun
```

Run it at the repo root so `functions/` is included. Add the custom domain
under the project's **Custom domains** tab.

## What the extra files do

| File | Purpose |
|---|---|
| `functions/download.js` | `/download` — direct APK redirect, arm64 by default. |
| `functions/releases.js` | `/releases` — the on-site release list. |
| `site/_headers` | Strict CSP (the page has no scripts), `nosniff`, no referrer, no framing, a week of caching for `/assets/*`. |
| `site/_redirects` | Only `/source` → the repository. `/download` and `/releases` are owned by the functions. |

## Local preview

Static page only:

```sh
python3 -m http.server 8080 --directory site
```

With the functions (needs Node):

```sh
npx wrangler pages dev site
```

Run at the repo root; `/download` and `/releases` then behave as in production.

## Keeping it honest

The wording follows `README.md`, `PROJECT.md` and `docs/SECURITY.md`. If a
claim there changes, change it here too. The phone picture is an illustration
(labelled as one), not a screenshot; replace it with real screenshots when
there are any. `assets/og.png` and `assets/apple-touch-icon.png` are rendered
from the SVGs — regenerate them if the logo or headline changes. The canonical
URL and `og:image` point at `https://maun.sadab.int.yt/`.
