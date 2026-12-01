# Native Google Play subscriptions

The app uses Google Play Billing 9.1.0, checked against Google's Maven metadata on 30 October 2026. Purchases remain unavailable until the backend enables its adapter and the owner configures approved products/base plans. No Razorpay checkout or external purchase link is offered inside Android.

Authenticated backend configuration supplies the package, opaque account identifier and Plus/Pro product/base-plan mappings. The app queries Google and displays localized regular recurring prices and renewal terms. Unknown packages, duplicate mappings, unsupported intervals and implicit introductory/personalized offers fail closed. Existing paid benefits disable new purchase buttons; the backend remains the authoritative duplicate-subscription check.

Callbacks and restored purchases are submitted only for the configured package/product and bound StoxSim account in PURCHASED state. Pending payments grant nothing. The backend verifies the provider, enforces ownership, acknowledges and updates existing entitlements. The client refreshes authoritative subscription/account state after verification; it never acknowledges, consumes or grants benefits. Purchase verification is bound to the original user inside the API session mutex, including after refresh, so a delayed callback cannot transmit an earlier account's token under another session.

Purchase tokens remain transient in memory and are neither persisted nor logged. Restore runs on billing connection and return to foreground, with an explicit Restore purchases action. Interrupted verification directs the user to restore rather than repurchase. Sign-out closes billing and cancels verification. Google Play's management URL supports cancellation; account deletion does not cancel Google billing. Billing history comes from the authenticated backend.

## Contract

- `GET /api/v1/billing/play/config`: `{enabled, packageName, obfuscatedAccountId, products:[{plan,productId,basePlanId}]}`.
- `POST /api/v1/billing/play/verify`: `{productId,purchaseToken}` → verified billing entry.
- `GET /api/v1/subscription`: existing authoritative benefits.
- `GET /api/v1/billing`: billing history.

## Validation and outstanding acceptance

Native compilation and all 70 unit tests passed on the restored branch on 5 November 2026 using `:app:testDebugUnitTest`. Coverage includes pending/unbound/cross-account purchases, malformed catalogs and delayed verification ownership. The Gradle distribution checksum comes from the official Gradle checksum endpoint. No real Play transaction was executed.

Run the complete Android CI debug/lint/instrumentation and unsigned release/AAB checks. Signed Play internal-track tests must cover new purchase, interruption/restart, restore, pending→paid, cancellation, renewal, decline, refund/revocation, provider outage, wrong StoxSim account and account deletion. Validate backend reconciliation, acknowledgment and RTDN identity/replay handling. Unit tests do not establish Play transaction readiness.

Owner inputs remain: approved catalog/prices, merchant/legal gates, least-privilege Android Publisher credentials, authenticated RTDN configuration, license testers, upload signing, actual Play signing certificate, internal-track installation and explicit activation/publication approval. Secrets do not belong in Android resources.

## Isolated Play license tests

The **StoxSim Billing Test** APK keeps the registered package `com.stoxsim.app` and
uses the HTTPS API origin supplied at build time. It stores its session separately
from the regular app and skips production email and referral links. The standard
release build uses the production API and requires the standard billing mode.
Google supports sideloading this build for a registered Play Console license
tester. Android requires installed builds of the same package to share a signing
identity, so use a device or Play Store emulator dedicated to the test build.
[Google Play Billing testing](https://developer.android.com/google/play/billing/test)

1. In Play Console, add your Google account to **License testing**. Configure the
   Plus and Pro products and monthly base plans for `com.stoxsim.app`. For India
   Play offers, the app expects ₹199 and ₹499 respectively. Use the test payment
   methods displayed by Google Play.
2. Use a fresh staging environment with separate API and web HTTPS domains and
   independent database, JWT and purchase-token secrets. In `deploy/staging`,
   copy `.env.example` to a test-specific private env file and configure its
   staging domains, database user/password and mail. Set the extra values below.
   Create a verified StoxSim test account on this site for each listed email.

   ```dotenv
   STOXSIM_PLAY_LICENSE_TEST_EMAILS=tester@example.test
   STOXSIM_PLAY_PLUS_PRODUCT=stoxsim_plus
   STOXSIM_PLAY_PRO_PRODUCT=stoxsim_pro
   STOXSIM_PLAY_PLUS_BASE_PLAN=monthly
   STOXSIM_PLAY_PRO_BASE_PLAN=monthly
   STOXSIM_PLAY_TOKEN_ENCRYPTION_KEY=<fresh 32-byte hex key>
   STOXSIM_PLAY_LICENSE_TEST_CREDENTIALS_FILE=/absolute/path/to/test-publisher.json
   STOXSIM_PLAY_NOTIFICATION_EMAIL=push@your-project.iam.gserviceaccount.com
   ```

   Use an Android Publisher service account with access to this Play app. Make
   the credentials file readable by the container's non-root `stoxsim` user.
   The overlay mounts it read-only. Configure an authenticated Pub/Sub push
   subscription for the app's RTDN topic to the isolated API's
   `/api/v1/billing/play/notifications` endpoint. Set the audience to its full
   HTTPS URL and use the same push identity as above. This subscription can
   coexist with any production push subscription.
3. From `deploy/staging`, build and start the isolated stack on the staging host:

   ```sh
   docker compose --env-file .env.play-license-test -f compose.yml -f play-license-test.compose.yml up -d --build --wait
   ```

   The overlay uses the `stoxsim-play-license-test` Compose project and a fresh
   `stoxsim_play_license_test` database. Use synthetic accounts and data for this
   stack. The staging Caddy service binds 80 and 443, so allocate an available
   ingress for those test domains if those ports are already in use.
4. From `mobile/android/project` on Windows, build and install the test APK:

   ```powershell
   .\gradlew.bat :app:assemblePlayLicenseTest "-PstoxsimPlayLicenseTestApiUrl=https://api.staging.stoxsim.com"
   adb install app\build\outputs\apk\playLicenseTest\app-playLicenseTest.apk
   ```

   Open **StoxSim Billing Test**, sign in with your verified StoxSim test
   account and open **Plan & practice accounts**. Before approving any checkout,
   confirm that Google Play shows your license tester account and a test payment
   method. The backend will accept test purchases only when Google returns the
   `testPurchase` resource and account/product verification passes.
5. Verify approved and declined checkout, interruption and restore, renewal,
   cancellation while access is still valid, and expiry. Compare the test
   subscription and practice accounts with the isolated web app. Confirm the
   subscription is marked **TEST**. Exercise cancellation and expiry before
   shutting down the test stack. Authoritative provider calls still require
   your Play Console setup and test accounts.

## Catalog change

Keep existing product IDs for restore and use new monthly base plans or preserve existing price cohorts when updating Play Console. Set new India prices to ₹199 for Plus and ₹499 for Pro. StoxSim pins the base plan of each verified purchase, and the Android app shows Play’s localized price for an eligible monthly offer. India checkout offers must match the new catalog. Existing cohorts and renewals must be preserved in Play Console. [Google Play price changes](https://developer.android.com/google/play/billing/price-changes).
