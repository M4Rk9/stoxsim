# G1 public discovery

This increment retains the Next.js application, auth, CSP, billing, market and Android contracts. Public route catalog: /features/{finwiz-ai,scenario-lab,stoxie,strategy-journal,us-markets,futures-options,competitions,stock-research}. Existing paper trading, India, learning, Academy and calculator paths remain canonical. Illustrations are schematic, not live data. Stoxie is described as current company-news coverage plus planned broader functionality, not an implemented standalone feed.

Validation: run frontend typecheck, build, public-discovery and public-resources Playwright specs, existing auth and workspace regression suites, then mobile/desktop Lighthouse and production smoke tests. The nonce-bearing root layout and no-store headers are intentionally preserved; server HTML remains crawlable. Do not relax CSP or cache private responses. No measured Lighthouse or screenshots are supplied by this change. G2 and G3 remain separate.
