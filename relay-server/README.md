# StudioPulse Compression Relay

Optional cloud pre-fetcher & asset stripper you can run inside **GitHub Codespaces**, **Cloud Shell**, or **Cloud Run** so heavy HTML pages, `<video>`/`<audio>` tags, `srcset` attributes, preload hints, and JSON-LD bloat are stripped remotely before reaching your mobile data plan.

## Quick Start (GitHub Codespaces or Node 18+)

```bash
cd relay-server
npm start
```

1. In GitHub Codespaces, set port `8787` visibility to **Public** under the **Ports** tab.
2. Copy the forwarded `https://...-8787.app.github.dev` URL.
3. Open **StudioPulse → Shield → Compression Relay (Optional)**, paste the URL, and tap **Test**.
