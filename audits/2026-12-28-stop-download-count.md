# Audit · the website stops counting downloads

- **Date:** 2026-12-28
- **The owner:** "Podemos parar este tracking de downloads."
- **What changed:** `site/assets/count.js` no longer sends taps on "Baixar o Oiê"; `scripts/downloads.sh` and its docs are gone.
- **Skills:** nothing visible changes (no flow, layout, colour or copy), so the four design audits don't apply.
- **Checked:** in a browser, on the published address served from this copy: one visit is sent, and a tap on either "Baixar" button sends nothing. The footer ("Este site conta as visitas…") is still true.
