# Market-data public-release permission gate

**Scope of recorded approval.** The September register covers the educational paper-trading use described below. For the paid release, confirm the actual permitted price-data lag, use in derivatives and competitions, AI research, redistribution and referral terms. See the [December release assessment](PRODUCTION_READINESS_AUDIT.md#financial-ai-and-data-rights-decision) and obtain written scope confirmation before expanding these uses.

Running provider SDKs or holding API credentials does not by itself grant StoxSim the right to display, cache, derive from, or redistribute market data to public users. Do not make production registration public until every required row below is approved.

## Approval register

| Source | StoxSim use | Required evidence | Status |
|---|---|---|---|
| Upstox / Upstox Analytics | India quotes, candles, indices, movers, instrument catalogue and company fundamentals | Written confirmation from Upstox covering display to StoxSim users, API/WebSocket use and processing for calculations, analytics and paper trading; applicable API rate limits remain mandatory | **Approved — reviewed 2026-09-09; evidence retained privately** |
| Alpaca Market Data | United States quotes, bars, benchmarks, movers and derived portfolio values | Written confirmation covering StoxSim's educational paper-trading display and use; selected-feed limits, rate limits and applicable attribution remain mandatory | **Approved — reviewed 2026-09-09; evidence retained privately** |
| SEC EDGAR | United States filing-derived fundamentals | Recorded review of SEC fair-access guidance, request identification, rate limits, source attribution and treatment of filing-derived facts | **Reviewed 2026-08-25** — see [SEC_EDGAR_COMPLIANCE.md](SEC_EDGAR_COMPLIANCE.md) |

Useful provider references:

- [Alpaca Market Data FAQ](https://docs.alpaca.markets/docs/market-data-faq)
- [Alpaca market-data plans](https://alpaca.markets/data)
- [SEC developer resources](https://www.sec.gov/about/developer-resources)

Provider terms can change. The approval evidence, not this checklist, controls whether a source is releasable.

## Runtime release controls

The production bundle is intentionally fail-closed even when valid provider credentials are present.

- `UPSTOX_PUBLIC_SERVING_ENABLED=false` blocks Upstox provider clients, the live stream and background instrument synchronization.
- `ALPACA_PUBLIC_SERVING_ENABLED=false` blocks Alpaca provider clients, polling and background instrument synchronization.
- `STOXSIM_PUBLIC_REGISTRATION_ENABLED=false` closes new account registration.
- Registration also requires both provider-serving switches to be enabled, so opening registration alone cannot bypass the market-data gate.

The official production Compose file defaults all three switches to `false`. Local and test environments remain configurable independently so provider integration can still be validated before launch.

**These switches are operational controls, not evidence of permission.** Set a provider-serving switch to `true` only after the written approval or applicable contract/plan terms have been reviewed and the deployed feed, caching, derived values, attribution and fan-out behavior match those rights. Set `STOXSIM_PUBLIC_REGISTRATION_ENABLED=true` only after both provider checks and the final release checklist are complete.

## Questions each approval must answer

Ask the provider to confirm all of the following in writing:

- May StoxSim show the data to authenticated public-beta users?
- Which exchanges, feeds, fields and delay classes are permitted?
- May StoxSim cache quotes, candles, fundamentals and instrument metadata, and for how long?
- May it calculate and display derived values such as movers, returns, P/L and portfolio value?
- Are screenshots, demos, support diagnostics or downloadable account exports allowed to contain data?
- What attribution, logos, timestamps and delayed-data labels are required?
- Are there user-count, geography, non-commercial, educational or pricing limits?
- Are WebSocket delivery and server-side fan-out to users permitted?
- What deletion, audit, incident-reporting or access-control obligations apply?
- Does public launch require a different contract or data vendor agreement?

## Evidence handling

For each source, keep the following outside the public repository:

1. Provider contact name and official email address.
2. Dated email, ticket, signed agreement or exact terms/plan snapshot.
3. Approved StoxSim use case, feed and audience.
4. Required attribution and technical controls.
5. Renewal or re-review date.
6. Named owner who confirmed the production configuration matches the approval.

Record only the evidence reference and approval date in the release ticket. Never commit provider credentials, private contracts or personal contact details.

## Release decision

Before public launch, the release owner must check:

- [x] Upstox written approval for StoxSim's educational paper-trading display and calculation use was reviewed on 2026-09-09; evidence is retained privately.
- [x] Alpaca written approval for StoxSim's educational paper-trading display and use was reviewed on 2026-09-09; evidence is retained privately.
- [x] SEC fair-access and attribution review is recorded in [SEC_EDGAR_COMPLIANCE.md](SEC_EDGAR_COMPLIANCE.md).
- [ ] Required attribution appears in the product.
- [ ] Cache retention and WebSocket fan-out match the approved rights.
- [x] A fallback exists to disable either provider without breaking authentication or account access.
- [ ] Legal counsel or the accountable operator has reviewed the public Terms, Privacy Notice, Cookie Notice and Risk Disclaimer.
- [ ] `support.stoxsim@gmail.com` receives inbound mail; switch the public contact to domain aliases when they are configured.
- [ ] The legal operator name and contact details are confirmed before the draft PR is made ready.

Provider permission has been recorded, but keep the release private until every remaining operational, security, attribution and launch item is complete. A provider outage is an operational issue; missing or withdrawn display permission is a release blocker.
