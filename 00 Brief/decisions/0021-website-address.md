# 0021 · The website lives at oie.ogabriel.xyz

- **Date:** 2026-12-15
- **Decided by:** the owner: "Oie has a github page.. I want you to also do a subdomain on ogabriel.xyz to it".
- **Before:** the site was at https://gabrielbr.github.io/oie-releases/, a long address that says GitHub, not Oiê.
- **Decision:**
  - The site is served at https://oie.ogabriel.xyz/, Gabriel's lab domain, by the same GitHub Pages on `gabrielbr/oie-releases`.
  - `site/CNAME` holds the address, so the site workflow's force-push keeps it.
  - DNS: a CNAME `oie` → `gabrielbr.github.io` on Cloudflare, DNS only, so GitHub issues and renews the certificate.
  - GitHub redirects the old address, so links already shared, and the links inside the app (`Intro.kt`), keep working. The app isn't changed now.
  - `assets/count.js` counts on both hosts.
- **What it costs:** nothing new: no server, still GitHub Pages.
- **Revisit if:** oie.app is registered (STATUS). Then it takes this place, and oie.ogabriel.xyz redirects to it.
