# Billing acceptance evidence

PR [#219](https://github.com/M4Rk9/stoxsim/pull/219/checks) is the source of candidate CI results. The backend suite runs with PostgreSQL and mocked provider adapters; browser checkout uses fixtures, and Android device automation runs on an emulator. The existing [#218 evidence](https://github.com/M4Rk9/stoxsim/pull/218) reports 548 backend and 194 browser tests for its own SHA. It does not certify a merchant transaction or a Play-installed build.

Local execution: backend main and test source compilation passed with Java 21. Web npm ci, typecheck, production build, icon/graphic generation and both asset-link tests passed. Eleven deployment/operations fixture commands passed. The local edge-test script required Docker; the local Android wrapper could not download its distribution and the local browser could not launch Chromium. Use GitHub job evidence for those suites. Read-only public checks returned 200 for the site, Privacy, deletion and readiness, and the health endpoint returned UP. No authenticated production user journey, provider sandbox purchase, live payment or Play device purchase was executed by this audit.

| # | Scenario | Repository evidence or remaining acceptance step |
|---|---|---|
| 1 | Web Plus | LiveBillingIntegrationTest: captured, owned INR invoice activates Plus. Repeat through merchant test checkout. |
| 2 | Web Pro | verifiedProWebsitePaymentUsesProCatalogPriceAndBenefits checks 49900 paise and 50 credits. Repeat through merchant checkout. |
| 3 | Play Plus | initialPlayNotificationAndRestoreShareOneVerifiedEntitlement; isolated license-test suite. Need actual Play tester. |
| 4 | Play Pro | overlappingVerifiedPaymentsRetainTheHighestValidTierUntilItEnds verifies a Pro Play purchase. Need localized Pro checkout and acknowledgment on the test phone. |
| 5–6 | Each provider unlocks both clients | Both clients read backend subscription and sandbox state. On one account inspect Finwiz depth, credits and sandboxes on both clients after a purchase from each provider. Device/provider acceptance outstanding. |
| 7–9 | Cancel, expire, buy again | paidAccessSurvivesProviderCancellationAndClearsCheckoutWhenPeriodEnds; sameAccountCanResubscribeWithALinkToAnExpiredPlayAgreement. Confirm renewal stops in provider dashboard. |
| 10–12 | Failure, abandoned reservation, pending → paid | Learner billing browser fixtures, knownRazorpayCheckoutIsRecoverableAfterStatusReadFailure, Play pending and acknowledgment recovery tests. Actual declined test payment and app interruption outstanding. |
| 13–15 | Duplicate callback, invalid signature, token replay | Signed webhook, original body/HMAC, OIDC, distinct event IDs and cross-account restore tests. Compare balances and credits after duplicate deliveries. |
| 16–17 | Renewal succeeds or fails | renewalRefillsOnceAndWrongInvoiceCannotGrant and fixedGraceAndOutageCannotExtendExpiredAccess. Exercise accelerated Play renewal, grace and account hold, and failed Razorpay mandate in test environments. |
| 18 | Plan change | Known linked predecessor and verified overlap tests; UI prevents a second deliberate active subscription. Check the provider-supported end/resubscribe path, both expiry orderings and any approved linked replacement. No promise of immediate in-app prorated switching. |
| 19 | Refund/revocation | Historical refund, dispute and authoritative voided Play order tests. Compare money movement, revocation and renewal separately on the provider. |
| 20–21 | Reinstall / new device | CI tests account binding and restore logic. Install through Play twice, sign in on another device, restore and compare with web. Manual acceptance outstanding. |
| 22 | Other provider active or provider race | Account lock and checkout eligibility, authenticated pre-purchase history, overlap projection. Exercise web Plus and independently verified Play Pro; expiring Pro must preserve Plus. |
| 23 | Temporary provider outage | Failed acknowledgment retried by worker, local deadlines and checkout recovery. Verify no duplicated reservation or replenishment after recovery. |
| 24–25 | Sales disabled / valid access maintained | New sales-pause integration tests cover Razorpay cancellation/refresh, Play RTDN/restore and provider independence. Test the empty pilot list and one approved learner while another remains blocked. |

For each real sandbox result retain build SHA, masked local reference, provider mode, UTC time, expected and observed plan/expiry, renewal status and outcome on each client. Keep screenshots and provider IDs private. Before reporting production validation, record owner-authorized live proof independently. Razorpay's separate test adapter and Google's license-test profile intentionally exercise different environments from production.
