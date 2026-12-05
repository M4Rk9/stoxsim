import { expect, test, type Page, type Route } from "@playwright/test";

const entry = { id: "21212121-2121-4121-8121-212121212121", provider: "RAZORPAY", plan: "PLUS", providerReference: "sub_fixture", status: "CREATED", currentPeriodEnd: null, accessUntil: null, cancellationStatus: "NONE", managementUrl: null };
const catalog = { plan: "FREE", plans: ["FREE", "PLUS", "PRO"].map((plan, i) => ({ plan, displayName: ["Free", "Plus", "Pro"][i], monthlyPriceInr: [0, 199, 499][i], entitlements: { finwizTier: "BASIC", analyticsTier: "BASIC", scenarioCredits: 3 } })) };
async function respond(route: Route, body: unknown, status = 200) {
  const preflight = route.request().method() === "OPTIONS";
  await route.fulfill({ status: preflight ? 204 : status, headers: { "Content-Type": "application/json", "Access-Control-Allow-Origin": route.request().headers().origin ?? "http://localhost:3000", "Access-Control-Allow-Credentials": "true", "Access-Control-Allow-Headers": "authorization,content-type", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" }, body: preflight ? undefined : JSON.stringify(body) });
}
async function signedIn(page: Page) {
  await page.addInitScript(() => sessionStorage.setItem("stoxsim-session", JSON.stringify({ accessToken: "fixture", user: { id: "billing-user", email: "billing@example.test", displayName: "Billing Learner", emailVerified: true, accounts: [] } })));
  await page.route("**/api/v1/subscription", route => respond(route, catalog));
  await page.route("**/api/v1/billing/membership", route => respond(route, {
    enabled: false, emailVerified: true, keyId: null, amountPaise: 4900, accessUntil: null, pendingOrderId: null,
  }));
}
test("disabled billing never opens provider checkout", async ({ page }) => {
  await signedIn(page); let checkoutCalls = 0;
  await page.route("**/api/v1/billing", route => respond(route, { enabled: false, razorpayEnabled: false, googlePlayEnabled: false, keyId: null, entries: [] }));
  page.on("request", req => { if (new URL(req.url()).hostname === "checkout.razorpay.com") checkoutCalls++; });
  await page.goto("/billing");
  await expect(page.getByRole("button", { name: "Choose Plus", exact: true })).toBeDisabled();
  await expect(page.getByRole("button", { name: "Choose Pro", exact: true })).toBeDisabled();
  await expect(page.getByText("₹199/month")).toBeVisible(); await expect(page.getByText("₹499/month")).toBeVisible();
  expect(checkoutCalls).toBe(0);
});

test("one-time membership verifies checkout with the backend before showing Plus access", async ({ page }) => {
  await signedIn(page);
  let membership = { enabled: true, emailVerified: true, keyId: "rzp_test_fixture", amountPaise: 4900, accessUntil: null as string | null, pendingOrderId: null as string | null };
  let verified: Record<string, string> | null = null;
  await page.route("**/api/v1/billing", route => respond(route, { enabled: false, razorpayEnabled: false, googlePlayEnabled: false, keyId: null, entries: [] }));
  await page.route("**/api/v1/billing/membership", route => respond(route, membership));
  await page.route("**/api/v1/billing/membership/orders", async route => {
    expect(route.request().postDataJSON().requestKey).toMatch(/^[0-9a-f-]{36}$/);
    await respond(route, { orderId: "order_fixture", amount: 4900, currency: "INR" });
  });
  await page.route("**/api/v1/billing/membership/verify", async route => {
    verified = route.request().postDataJSON();
    membership = { ...membership, accessUntil: "2099-01-01T00:00:00Z" };
    await respond(route, { accessUntil: membership.accessUntil });
  });
  await page.route("https://checkout.razorpay.com/v1/checkout.js", route => route.fulfill({
    contentType: "application/javascript",
    body: 'window.Razorpay = class { constructor(options) { this.options=options; } on() {} open() { window.checkoutOrder=this.options.order_id; this.options.handler({razorpay_order_id:"order_fixture",razorpay_payment_id:"pay_fixture",razorpay_signature:"a".repeat(64)}); } };',
  }));
  await page.goto("/billing");
  await page.getByRole("button", { name: "Get 30 days of Plus" }).click();
  await expect(page.getByRole("status").filter({ hasText: "Payment verified. Plus membership is active until" })).toBeVisible();
  expect(await page.evaluate(() => Reflect.get(window, "checkoutOrder"))).toBe("order_fixture");
  expect(verified).toEqual({
    razorpay_order_id: "order_fixture",
    razorpay_payment_id: "pay_fixture",
    razorpay_signature: "a".repeat(64),
  });
  await expect(page.getByText(/Plus membership active until/)).toBeVisible();
});

test("failed one-time payment shows an error without calling verification", async ({ page }) => {
  await signedIn(page);
  let verifications = 0;
  await page.route("**/api/v1/billing", route => respond(route, { enabled: false, razorpayEnabled: false, googlePlayEnabled: false, keyId: null, entries: [] }));
  await page.route("**/api/v1/billing/membership", route => respond(route, {
    enabled: true, emailVerified: true, keyId: "rzp_test_fixture", amountPaise: 4900, accessUntil: null, pendingOrderId: null,
  }));
  await page.route("**/api/v1/billing/membership/orders", route => respond(route, { orderId: "order_fixture", amount: 4900, currency: "INR" }));
  await page.route("**/api/v1/billing/membership/verify", async route => { verifications++; await respond(route, {}); });
  await page.route("https://checkout.razorpay.com/v1/checkout.js", route => route.fulfill({
    contentType: "application/javascript",
    body: 'window.Razorpay = class { constructor(options) { this.options=options; } on(event, callback) { this.failed=callback; } open() { this.failed(); this.options.modal.ondismiss(); } };',
  }));
  await page.goto("/billing");
  await page.getByRole("button", { name: "Get 30 days of Plus" }).click();
  await expect(page.locator("main p[role=alert]")).toContainText("Payment failed. No Plus access was granted");
  await expect(page.getByRole("status").filter({ hasText: "Checkout closed. No payment was confirmed" })).toBeVisible();
  expect(verifications).toBe(0);
});

test("public recurring checkout stays disabled with a test key", async ({ page }) => {
  await signedIn(page);
  await page.route("**/api/v1/billing", route => respond(route, {
    enabled: true, razorpayEnabled: true, googlePlayEnabled: false, keyId: "rzp_test_fixture", entries: [],
  }));
  await page.goto("/billing");
  await expect(page.getByRole("button", { name: "Choose Plus", exact: true })).toBeDisabled();
  await expect(page.getByText("Website subscriptions are not available yet.", { exact: false })).toBeVisible();
});

test("checkout sends its receipt to the server and waits for verified access", async ({ page }) => {
  await signedIn(page); let created = false, refreshes = 0, requestKey = "";
  await page.route("**/api/v1/billing", route => respond(route, { enabled: true, razorpayEnabled: true, googlePlayEnabled: false, keyId: "rzp_live_fixture", entries: created ? [entry] : [] }));
  await page.route("**/api/v1/billing/subscriptions", async route => { if (route.request().method() === "POST") { created = true; requestKey = route.request().postDataJSON().requestKey; } await respond(route, entry); });
  await page.route("**/api/v1/billing/subscriptions/*/verify", async route => { if (route.request().method() === "POST") { expect(route.request().postDataJSON()).toEqual({ paymentId: "pay_fixture", signature: "a".repeat(64) }); refreshes++; } await respond(route, entry); });
  await page.route("https://checkout.razorpay.com/v1/checkout.js", route => route.fulfill({ contentType: "application/javascript", body: 'window.Razorpay = class { constructor(options) { this.options=options; } on() {} open() { this.options.handler({razorpay_payment_id:"pay_fixture",razorpay_signature:"a".repeat(64)}); } };' }));
  await page.goto("/billing");
  await expect(page.getByRole("button", { name: "Choose Plus", exact: true })).toBeDisabled();
  await page.getByRole("checkbox").check(); await page.getByRole("button", { name: "Choose Plus", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "Provider status refreshed" })).toBeVisible();
  expect(refreshes).toBe(1); expect(requestKey).toMatch(/^[0-9a-f-]{36}$/);
  await expect(page.getByRole("heading", { name: "PLUS · created" })).toBeVisible();
  const free = page.getByRole("region", { name: "Compare plans" }).locator("article").filter({ has: page.getByRole("heading", { name: "Free", exact: true }) });
  await expect(free).toContainText("Current plan");
  expect(await page.evaluate(() => sessionStorage.getItem("stoxsim-checkout:billing-user:PLUS"))).toBe(requestKey);
});

test("pending cancellation remains visibly pending and requires explicit confirmation", async ({ page }) => {
  await signedIn(page); let current = { ...entry, status: "ACTIVE", accessUntil: "2099-01-01T00:00:00Z", cancellationStatus: "NONE" }; let cancels = 0;
  await page.route("**/api/v1/billing", route => respond(route, { enabled: true, razorpayEnabled: true, googlePlayEnabled: false, keyId: "rzp_live_fixture", entries: [current] }));
  await page.route("**/api/v1/billing/subscriptions/*/cancel", async route => { if (route.request().method() === "POST") { cancels++; current = { ...current, cancellationStatus: "REQUESTED" }; } await respond(route, current); });
  await page.goto("/billing");
  page.once("dialog", dialog => dialog.dismiss()); await page.getByRole("button", { name: "Cancel renewal", exact: true }).click(); expect(cancels).toBe(0);
  page.once("dialog", dialog => dialog.accept()); await page.getByRole("button", { name: "Cancel renewal", exact: true }).click();
  await expect(page.getByRole("main").getByRole("alert")).toContainText("Renewal may still occur"); expect(cancels).toBe(1);
  await expect(page.getByRole("button", { name: "Retry cancellation" })).toBeVisible();
});

test("pending creation prevents duplicate checkout and unsafe management links stay hidden", async ({ page }) => {
  await signedIn(page);
  await page.route("**/api/v1/billing", route => respond(route, { enabled: true, razorpayEnabled: true, googlePlayEnabled: true, keyId: "rzp_live_fixture", entries: [{ ...entry, status: "CREATING", providerReference: null }, { ...entry, id: "other", provider: "GOOGLE_PLAY", managementUrl: "https://evil.example/" }] }));
  await page.goto("/billing"); await page.getByRole("checkbox").check();
  await expect(page.getByRole("button", { name: "Choose Plus", exact: true })).toBeDisabled();
  await expect(page.getByText(/Awaiting provider verification\. For help recovering this checkout/)).toBeVisible();
  await expect(page.getByRole("link", { name: "Manage in Google Play" })).toHaveCount(0);
});

test("cancelled history permits a new checkout and recoverable pending checkout can reopen", async ({ page }) => {
  await signedIn(page);
  let blocked = false;
  await page.route("**/api/v1/subscription", route => respond(route, { ...catalog, plan: "PLUS", effectivePlan: "FREE" }));
  await page.route("**/api/v1/billing", route => respond(route, {
    enabled: true, razorpayEnabled: true, googlePlayEnabled: false, keyId: "rzp_live_fixture",
    checkoutBlocked: blocked, razorpayBillingCycles: 12,
    entries: blocked ? [{ ...entry, status: "PENDING", canReopen: true, canCancel: true }]
      : [{ ...entry, status: "CANCELED", canReopen: false, canCancel: false }],
  }));
  await page.route("https://checkout.razorpay.com/v1/checkout.js", route => route.fulfill({
    contentType: "application/javascript",
    body: 'window.Razorpay = class { constructor(options) { this.options=options; } on() {} open() { window.checkoutOpened = this.options.subscription_id; } };',
  }));
  await page.goto("/billing");
  await expect(page.getByText(/up to 12 cycles/)).toBeVisible();
  await page.getByRole("checkbox").check();
  await expect(page.getByRole("button", { name: "Choose Plus", exact: true })).toBeEnabled();
  blocked = true;
  await page.getByRole("button", { name: "Reload billing" }).click();
  await expect(page.getByRole("button", { name: "Choose Plus", exact: true })).toBeDisabled();
  await page.getByRole("button", { name: "Reopen checkout", exact: true }).click();
  await expect.poll(() => page.evaluate(() => Reflect.get(window, "checkoutOpened"))).toBe("sub_fixture");
});
