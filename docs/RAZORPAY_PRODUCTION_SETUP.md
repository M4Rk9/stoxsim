# Enable live Razorpay subscriptions on StoxSim

The public website serves recurring Plus at ₹199/month and Pro at ₹499/month, for up to 12 cycles per agreement. A signed checkout receipt starts server-side reconciliation. The paid invoice and captured INR payment must belong to the subscription and match its agreed price before access is projected into the same StoxSim account used by web and Android.

## Configure Razorpay Dashboard

1. Select the correct merchant and **Live Mode**. Confirm live keys and Subscriptions are available. A completed test checkout validates the sandbox flow only.
2. Open **Account & Settings → Website and app settings → API Keys**. Obtain a matching live key pair. Store the secret directly in the private VPS environment.
3. Open **Subscriptions → Plans** under Payment Products. Inspect existing plans, then create any missing plan using **New Plan**. Set billing frequency to every **1 month**, currency **INR**, and the actual total recurring charge to **₹199.00** for Plus or **₹499.00** for Pro. Copy the two distinct live plan IDs beginning with `plan_`.
4. Open **Account & Settings → Website and app settings → Webhooks → Add New Webhook**. Enter `https://api.stoxsim.com/api/v1/billing/razorpay/webhook`. Generate a dedicated high-entropy secret (for example with a password manager) of at least 32 characters and save the exact same value on the VPS. Configure an alert email you monitor.
5. Select the available lifecycle events under **subscription** including authenticated, activated, charged, pending, halted, paused, resumed, updated, cancelled and completed. Also select **refund.processed** and available **payment.dispute.*** events. Save and enable the webhook. Confirm its mode and URL. Failed renewals are reconciled from subscription state and provider invoices. The handler authenticates the raw body and records the provider event ID after reconciliation commits.

[API keys](https://razorpay.com/docs/payments/dashboard/account-settings/api-keys/) · [Plans](https://razorpay.com/docs/payments/subscriptions/create-plans/) · [Subscription checkout signature](https://razorpay.com/docs/payments/subscriptions/integration-guide/) · [Webhook setup](https://razorpay.com/docs/webhooks/setup-edit-payments/) · [Webhook validation](https://razorpay.com/docs/webhooks/validate-test/)

## Deploy and configure the OVH VPS

1. Merge the reviewed PR. In GitHub Actions run **Production candidate** on main with the default public API origin. Once both images publish, run **Production deploy** on main with the candidate's **40-character commit SHA** as `image_tag` and `DEPLOY` as confirmation. Wait for the deployment to succeed with the existing configuration. The workflow ships the matching Compose bundle, migrations and read-only plan check. Razorpay credentials live on the VPS.
2. SSH into the production host and run the following in the existing deployment directory (the default for this installation is shown). Keep any private configuration backup outside the deployment bundle.

```bash
cd ~/stoxsim-production
chmod 600 .env
nano .env
```

Set one entry per name. Replace the descriptive placeholders with your own values.

```dotenv
STOXSIM_LIVE_PAYMENTS_APPROVED=true
STOXSIM_BILLING_LIVE_ENABLED=true
STOXSIM_BILLING_LIVE_KEY_ID=<live key ID beginning rzp_live_>
STOXSIM_BILLING_LIVE_KEY_SECRET=<matching live API key secret>
STOXSIM_BILLING_LIVE_PLUS_PLAN=<live monthly INR 199 plan ID>
STOXSIM_BILLING_LIVE_PRO_PLAN=<live monthly INR 499 plan ID>
STOXSIM_BILLING_LIVE_WEBHOOK_SECRET=<dedicated live webhook secret>
STOXSIM_BILLING_LIVE_SALES_PAUSED=true
STOXSIM_BILLING_PILOT_ACCOUNT_IDS=<verified StoxSim learner UUID for first purchase>
STOXSIM_BILLING_TEST_ENABLED=false
STOXSIM_RAZORPAY_MEMBERSHIP_ENABLED=false
```

The pilot list admits only named accounts during the pause. An empty value pauses everyone. This existing list is shared by paused billing providers, so review its current value if Play billing is already deployed. Keep existing Play settings. Live startup rejects simultaneous Razorpay test checkouts and ends opt-in sandbox and one-time test membership access while retaining their ledger history. Use a separate database/environment for subsequent sandbox testing.

3. Save the file and run the read-only plan check before changing the running container. It uses the exact Compose environment that the next backend will receive. Both tiers must pass. HTTP 401 points to authentication. For an invalid plan ID check the same live merchant's Plans page.

```bash
python3 check-razorpay-live.py
docker compose --env-file .env -f compose.yml up -d --no-deps --force-recreate --wait --wait-timeout 240 backend
docker compose --env-file .env -f compose.yml ps backend
```

Run the second command only after the first succeeds. Expect a healthy backend. Check the verified pilot account can select a plan at `https://stoxsim.com/billing` and that an unlisted learner cannot start checkout during the pilot.

## First live transaction and public launch

1. When ready to authorize a real recurring mandate, sign in to the pilot account, select Plus, and review the merchant, ₹199 recurring amount, frequency and duration. Check the same pending subscription if checkout is interrupted.
2. On return, verify the purchase in StoxSim billing history and in the **Live** Razorpay dashboard. Match the subscription ID, first paid invoice, captured ₹199 payment and access end date. A mandate authorization alone can precede the first captured invoice. Allow webhook delivery or use **Refresh status** on that purchase.
3. In the dashboard webhook delivery history confirm a successful response for the subscription event. Use a retry of the same event if available. The purchase, captured charge, verified end date and credit balance should stay the same.
4. Sign into web and Android with the same learner account. Check the effective Plus tier, expanded Finwiz, 10 Scenario Lab credits per renewal and Plus sandboxes. For Pro, the expected tier is full Finwiz and 50 credits. Reopening the app or refreshing billing should preserve usage. Match net settlement separately in Razorpay's settlement reports.
5. To open sales to all verified users, edit `.env`, set `STOXSIM_BILLING_LIVE_SALES_PAUSED=false`, and recreate the backend with the command above. On the website, confirm a verified non-pilot user can open the plan selection page. A second charge is unnecessary.

## Pause or roll back

Set `STOXSIM_BILLING_LIVE_SALES_PAUSED=true` and clear `STOXSIM_BILLING_PILOT_ACCOUNT_IDS` to stop new website sales. Recreate the backend. Keep live billing, keys and webhook delivery enabled so existing subscribers can refresh, cancel and receive renewal or refund updates. Existing mandates and already-issued checkouts can still complete with Razorpay.

For a code rollback, keep sales paused and confirm the previous immutable version supports the live ledger and current schema. From the deployment directory run `./rollback.sh`, then `docker compose --env-file .env -f compose.yml ps`. Check an existing subscription's billing history, access deadline and webhook delivery. Keep the billing database and payment history intact. Cancellation controls future collection. Refunds are a separate provider action. Verify both against the original purchase before reporting either outcome.

[Lifecycle and support procedures](LIVE_SUBSCRIPTIONS.md)
