# F&O trading workspace

Web and Android use the authenticated `/api/v1/derivatives` API.

- `analytics` returns the provider's index spot, open interest and available Greeks for an index and expiry. Missing metrics stay unavailable. The response carries the retrieval time. Analytics never authorize a fill.
- `candles` accepts a catalog contract ID, an optional underlying switch, and `1m`, `5m`, `15m`, `1h` or `1d`. Historical and current-session candles share the existing Upstox client. Expired-contract historical access is unavailable through this route.
- `pending` accepts a request UUID, contract, opening/closing action, lots, order kind and tick-aligned threshold. LIMIT and TARGET compare the executable bid/ask price with the threshold. STOP compares the last trade and executes at the current bid/ask. Gap slippage can occur on stops.
- Pending orders persist until cancellation, execution, rejection or expiry. The worker polls fresh quotes during regular executable exchange sessions. Funds remain available until execution. The worker rechecks funds and positions under the same wallet lock as immediate orders. Execution and status updates commit together. A position change cancels its outstanding closing orders. This includes a companion stop or target. Cancelled and rejected orders are visible in recent updates.
- Modifications and cancellations include a version. A competing execution or edit returns a conflict. Creation retries reuse the same request UUID.
- `history` paginates executed fills with `from`, `to`, `page` and `size`. `pnl` aggregates every fill in the requested date range independently of the history page. Dates use Asia/Kolkata and include the entire final date. Each request supports up to one year. `/pnl.csv` exports daily realized P&L and fill counts. Clients can export the same report through their download/save controls.

The native and web clients expose interval selection, contract/index charts, quote refresh, pending-order creation and management, date-range reports and export. Reports describe realized P&L and simulated zero charges. Open positions retain separate unrealized valuation.

## Validation

Regression coverage includes trigger direction and executable-side limits, duplicate pending creation, version conflicts, stop/target cancellation, history beyond 25 fills, report ownership, and provider missing/zero values. Run the derivative backend suites, browser acceptance, Android compilation/unit/lint and device tests before merging. A successful build does not establish live provider availability. Validate that with the configured Upstox account and supported contract catalog.
