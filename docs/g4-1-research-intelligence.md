# G4.1 research and market intelligence

Baseline: main `4debc0f3dd0bb76d211b9b147bef0a426fb5d0db` (PR #229).

## Audit and file-level plan

The repository inventory contains 1,503 entries. Review focuses on executable G4.1 paths and their existing tests, with G4.2/G4.3 surfaces inventoried for later PRs; this is not a claim of line-by-line verification of every file.

| Area | Existing implementation | G4.1 extension |
| --- | --- | --- |
| News | `market/news`, Upstox/Alpaca adapters, permission flags, company route, watchlist selector | Bounded cache and provider request budget; US-wide and selected India basket briefings; search and transparent headline topic filters; source-bound Finwiz explanations |
| Discovery | `ResearchSnapshot`, index/mover services and provider caches | Accessible selected-mover heatmap and index comparison; do not infer full-market breadth from truncated movers |
| Journal | `ReflectionService`, owned order linking, review reminders, portfolio history | Account-scoped realized outcomes using actual fills, fees and explicit matching; date/symbol filters and periodic review; retain existing history quality/tier controls |
| Scenario | `ScenarioService`, single valuation, atomic credits, request replay table | Atomic 2–4 scenario comparison from one valuation with existing per-scenario credit cost and replay storage; interactive combined chart |
| Finwiz | Provider gateway, tier depth, spend/usage budgets, output policy, explicit journal consent | Server-fetched headline evidence; no arbitrary URLs or scraped full articles; distinguish reporting, interpretation and unknowns |
| F&O | `DerivativeMarketData`, pending/expiry jobs, basket payoff, reports and web workspace | Review existing invariants and run targeted regressions before changing functioning execution |
| G4.2 | Academy catalogue (31 articles), 14 reviewed covers, six calculators, public route metadata | Separate PR; editorial research and image rights still required |
| G4.3 | Activity/cohort analytics, provider caches, controlled CI load suite, monitoring | Separate PR; measured deployment evidence required |

## Constraints

No paid services, changes to real payments or entitlement levels, production credentials, migrations that rewrite records, merge or deployment. Private responses stay authenticated and no-store. Native clients retain legacy contracts.

Provider documentation checked 2026-12-12: https://upstox.com/developer/api-documentation/get-news/ and https://docs.alpaca.markets/us/reference/news-3. Upstox offers instrument baskets, not a general economic feed; India briefing must explicitly disclose its selected-company coverage. Both existing provider permission flags remain off by default. API access alone is not display or image/AI processing permission.

## Validation

Measured locally on 13 December 2026:

| Check | Result | Scope |
| --- | --- | --- |
| Backend non-container regression suite | 329 passed, 0 failed/skipped | `mvn -Dtest='!*IntegrationTest' test`; includes security, billing, derivatives, Finwiz and provider/math tests |
| Final focused backend checks | 53 passed, 0 failed/skipped | Finwiz headline grounding/request quota, news mapping/cache/service, and stricter fill ordering; includes one additional test after the full suite |
| PostgreSQL 17.12 + Redis 7.2.11 integration | 74 passed, 0 failed/skipped | 15 F&O, 10 scenario, 3 journal, 35 billing, 11 routing/security; security inventory exercised 176 protected routes |
| Browser regression | 19 passed | Production Next build, Chromium 158, 390px and 1280px; seven new G4 checks plus existing growth/scenario tests |
| Frontend typecheck / production build | Passed | Existing Next/React/TypeScript versions; no dependency changes |
| Android asset association checks | 2 passed | Package/certificate validation only; no emulator/device or native build claimed |
| Git whitespace validation | Passed | `git diff --check` |

Docker was unavailable locally. The integration harness copied the five repository test classes and removed only Testcontainers startup/connection declarations, connecting the same Spring application/tests to disposable local PostgreSQL/Redis. The native Testcontainers suite still needs CI. Mockito used an explicit Java agent because this environment prevents self-attachment. Browser runs disabled video because the installed Chromium did not include Playwright ffmpeg. No assertions were skipped for these adaptations.

The final focused test run follows the journal query optimization and a new check that news explanations use only approved headline evidence and the existing request quota. Screenshot-only test refinements were rechecked separately. Payment tests used fixture providers and synthetic keys; no real payment was initiated.

### Measured public-page performance

One anonymous mobile Lighthouse 13.8.0 run on the local production build of `/market-discovery`: **Performance 78, Accessibility 100, Best Practices 100, SEO 100**. LCP 1.0s, CLS 0, total blocking time 980ms. The performance target of 90 is **not met** by this run. Lighthouse warned that the workspace CPU was slower than expected. Default simulated mobile network/4× CPU throttling was used; measurements are not production capacity, field Core Web Vitals or INP. Main-thread JavaScript remains an explicit G4.3 follow-up. [Machine-readable measurement summary](g4-1-lighthouse-summary.json).

### Desktop/mobile evidence

These are actual Chromium screenshots of the implemented pages with explicitly synthetic fixtures, not live market news, live prices or real account performance. Provider images remain disabled. Fixed navigation is included; horizontally scrollable trade tables preserve the narrow-screen layout.

| Page | Desktop (1280px) | Mobile (390px) |
| --- | --- | --- |
| Stoxie headline briefing | [Screenshot](screenshots/g4-1/g4-stoxie-1280.png) | [Screenshot](screenshots/g4-1/g4-stoxie-390.png) |
| Same-baseline scenarios | [Screenshot](screenshots/g4-1/g4-comparison-1280.png) | [Screenshot](screenshots/g4-1/g4-comparison-390.png) |
| Journal performance | [Screenshot](screenshots/g4-1/g4-journal-1280.png) | [Screenshot](screenshots/g4-1/g4-journal-390.png) |

**Acceptance remains open:** native CI, native Android build/device checks, production provider permissions/coverage, production performance/CWV, and the broader G4.2/G4.3 requirements are not claimed complete.

## Implemented behavior

- **Stoxie:** company/watchlist news plus US provider-wide and explicitly limited India basket briefings. Search and headline-keyword topics operate on the loaded feed. Canonical URL deduplication spans the India basket. A 256-entry process-local cache holds successful/empty responses for five minutes and failures for one minute, with one in-flight upstream request and 24 requests/minute per process. Existing provider timeouts apply. Failures offer original-source navigation; no unlicensed substitute feed is enabled.
- **Finwiz:** a server-selected headline can be explained only after explicit sharing consent. The submitted URL identifies an article already returned by the authorized feed; it is never fetched. The existing server-selected depth, request reservations, provider chain, output policy and spend limits remain in use. Prompts separate reported claims, possible interpretation and unknowns; a source citation is attached by the server. This is not full-article analysis or independent fact verification, and an LLM can still be wrong.
- **Discovery:** index-change comparisons, sector benchmark context where present, full tracked-universe breadth before the top-mover cut, and a filterable selected-mover heatmap. Quotes retain status and timestamps; missing/simulated prices do not become verified breadth. Tiles have equal area and are not sector/market-cap returns. These reuse existing snapshot requests without background polling.
- **Journal:** account-owned delivery equity/ETF performance uses actual fills from inception through the report end, rounded weighted-average matching consistent with the trading engine, and allocated entry/exit costs. Partial exits contribute realized P&L; wins/losses, expectancy and average outcomes count complete flat-to-flat cycles. Symbol/date filters, paginated exits and weekly/monthly totals share the same matched history. Only uniquely linked acquisition notes receive strategy attribution. Existing observed equity history and its tier-controlled drawdown remain available.
- **Scenario Lab:** two to four distinct hypothetical paths share exactly one valuation inside a repeatable-read transaction. One credit is charged per path, atomically. One client request ID replays the stored comparison without additional charges; incompatible reuse conflicts. Combined charts, step inspection and per-holding tables support two new synthetic crash/recovery-inspired paths. No empirical return distribution is inferred from a few synthetic paths.
- **F&O:** retained existing order, trigger, payoff, report and expiry safeguards. Contract chart normalization now rejects null bars/timestamps and negative volume before validation. Existing position/Greeks availability and simulation disclosures are preserved.

## API and accounting notes

| Endpoint | Contract |
| --- | --- |
| `GET /api/v1/instruments/news/{region}` | Authenticated market briefing; `INDIA` or `UNITED_STATES`; existing news status envelope |
| `POST /api/v1/finwiz/news` | `region`, optional paired `exchange`/`symbol`, exact `articleUrl`, UUID `requestId`, `shareHeadline:true`; existing Finwiz response/allowance |
| `GET /api/v1/accounts/{id}/journal/performance` | `from` and `to` inclusive ISO dates in the account market timezone; optional `symbol`, zero-based `page`, `size` 1–100 |
| `POST /api/v1/accounts/{id}/scenarios/compare` | UUID `requestId` plus 2–4 existing scenario request objects without nested request IDs |

All four response paths are authenticated and no-store. Old company-news, market-mover and single-scenario contracts remain compatible; additions are nullable/new fields or separate routes. The journal permits a report range of at most one year and matches at most 10,000 prior fills. Oversized, incomplete, mixed-currency or ambiguous same-timestamp fill histories return unavailable instead of partial statistics. Existing rows are not repaired or rewritten. Deposits/rewards are not trade profit, and F&O is not combined with delivery positions. Corporate actions are not reconstructed from prices.

Entry fees are allocated when shares exit in this report. The account's existing realized-profit ledger can recognize entry charges when the buy executes, so intermediate totals can differ while a position remains open. A cycle closed within a date range includes earlier partial exits in its cycle-level statistics; period realized P&L counts only exits within the requested dates. Open-position count is account-wide at the report end. An empty or incomplete observed history does not produce a fabricated equity curve, return or drawdown.

The journal query aggregates note attribution once per account before joining fills. There are no new schema migrations, jobs, paid dependencies, payment switches or balance mutations. Scenario comparison results use the existing `scenario_run` storage and existing export/deletion paths. Cache rate limits are per backend process; multi-instance global coordination is not claimed.

## Owner configuration and remaining limits

| Setting | Default | Requirement before enabling |
| --- | --- | --- |
| `UPSTOX_NEWS_ENABLED` / `ALPACA_NEWS_ENABLED` | Existing default: false | Provider credentials and permission for the intended display/redistribution use; existing public-serving guards still apply |
| `NEWS_AI_PROCESSING_ENABLED` | false | Permission to send headlines from every enabled feed to the configured AI processors; each user must also opt in per explanation flow |
| `UPSTOX_NEWS_IMAGES_ENABLED` | false | Confirm image use rights, allowed caching and attribution requirements for the provider feed |
| `ALPACA_NEWS_IMAGES_ENABLED` | false | Confirm image use rights, allowed caching and attribution requirements for the provider feed |

Image URLs accept only approved HTTPS raster paths on `assets.upstox.com` and `cdn.benzinga.com`, without credentials, query strings or fragments. Next Image optimizes them; failed images disappear. No stock photos or fabricated reporting are substituted. These controls do not themselves establish copyright permission. Provider photos were not exercised against production credentials.

India coverage remains a disclosed ten-company basket because the configured adapter exposes instrument news. There is no authorized second equivalent provider for automatic failover, comprehensive economic news or independently verified sector classifications. US provider-wide news may include crypto. Sector comparison uses available benchmark indices, not a new full-sector dataset. Public educational discovery content remains crawlable; private/licensed data is not newly made anonymous.

Finwiz's existing research, journal-consent and Academy context paths were retained. The new path adds headline evidence; it does not automatically send portfolio/scenario history to an AI provider. Native Android contracts remain compatible, but the new web comparison/report screens are not native Android feature parity. Academy expansion, broader UI/SEO, infrastructure/analytics work and comprehensive theme/accessibility validation remain G4.2/G4.3 scope.

## Release and manual checks

1. Review this PR and require the repository's backend, frontend, security, Android and browser CI gates. Local adapted integration runs do not replace native Testcontainers CI.
2. Merge/deploy only after owner approval, using the existing production pipeline. No new migration or backfill is needed. Keep the new permission flags false unless authorization is confirmed.
3. On the deployed candidate, verify India/US provider status, timestamps, empty/error states and the allowed source links with the owner's actual provider configuration. Verify image credits and permission before enabling photos.
4. With two test accounts, verify isolation of journal reports, linked notes and scenario results. Compare a full close and partial exits against recorded fill charges. Verify replay after a simulated client timeout consumes no additional scenario credits.
5. Check actual Free/Plus/Pro limits, Finwiz allowance/provider failure, existing subscriptions, Android research/trading, and F&O pending/stop/target/expiry paths in the normal release process.
6. Roll back application images through the existing deployment procedure if necessary; no schema rollback is introduced. New comparison rows can remain stored safely. Disabling the new news flags requires restarting backend instances; previously optimized public image URLs may remain in caches and must be purged separately if rights are withdrawn.

No merge, deployment, production load test, live payment or live provider request has been performed by this work.
