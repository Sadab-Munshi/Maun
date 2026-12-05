# The Maun landing page

A single static page that introduces Maun and links to the signed APK on
GitHub Releases. Plain HTML and CSS — **no JavaScript, no build step, no web
fonts, no third-party requests** — so it can be hosted anywhere that serves
files. It was made for Cloudflare Pages.

The palette and the logo are the app's own (`android/.../ui/Theme.kt` and
`res/drawable/ic_launcher_foreground.xml`), in light and dark.

## Deploy on Cloudflare Pages

**From the repository (recommended):**

1. Cloudflare dashboard → **Workers & Pages → Create → Pages → Connect to Git**.
2. Pick `Sadab-Munshi/Maun`.
3. Build settings:
   - **Build command:** *(leave empty)*
   - **Build output directory:** `site`
4. Deploy. Every push to `main` that touches `site/` redeploys automatically.

**Or by direct upload, from a checkout:**

```sh
npx wrangler pages deploy site --project-name maun
```

Either way, add your custom domain under the project's **Custom domains** tab.

## What the extra files do

| File | Purpose |
|---|---|
| `_headers` | Cloudflare Pages response headers: a strict CSP (the page has no scripts), `nosniff`, no referrer, no framing, and a week of caching for `/assets/*`. |
| `_redirects` | Stable links: `/download` → the latest GitHub release, `/releases` → all releases, `/source` → the repo, `/security` → the security model. They never need editing when a new version ships. |

The download buttons use `/download`, which always points at
`releases/latest` — **the page never hard-codes a version number**, so it does
not drift when a release is published.

## After the domain is known

`og:image` in `index.html` is a relative path. Social crawlers prefer an
absolute one; once the domain exists, set

```html
<meta property="og:image" content="https://YOUR-DOMAIN/assets/og.png">
```

and add `<link rel="canonical" href="https://YOUR-DOMAIN/">`.

## Local preview

```sh
cd site
python3 -m http.server 8080
```

`_headers` and `_redirects` are Cloudflare features, so `/download` will not
redirect locally — use the GitHub links in the page footer instead.

## Keeping it honest

The wording follows `README.md`, `PROJECT.md` and `docs/SECURITY.md`. If a
claim there changes, change it here too. The phone picture is an illustration
(labelled as one), not a screenshot; replace it with real screenshots when
there are any. `assets/og.png` and `assets/apple-touch-icon.png` are rendered
from the SVGs — regenerate them if the logo changes.
