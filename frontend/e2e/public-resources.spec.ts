import { test, expect } from "@playwright/test";
import articles from "../app/academy/articles.json";
import { calculators, evaluate } from "../app/calculators/models";

test("calculator arithmetic, boundaries and validation", () => {
  function result(slug: string, overrides: Record<string,string> = {}) {
    const model = calculators.find(c => c.slug === slug)!;
    return evaluate(model, {...Object.fromEntries(model.fields.map(f => [f.key, String(f.initial)])), ...overrides});
  }
  expect(result("sip", {years:"1", rate:"12"})).toContain("12,682.50");
  expect(result("sip", {rate:"0"})).toContain("24,000.00");
  expect(result("compound-interest")).toContain("12,100.00");
  expect(result("cagr")).toBe("Annualised growth 10.00%");
  expect(result("cagr", {end:"0"})).toContain("-100.00%");
  expect(result("position-sizing")).toBe("32 whole shares");
  expect(result("position-sizing", {cash:"100000"})).toBe("50 whole shares");
  expect(result("position-sizing", {cash:"100"})).toBe("0 whole shares");
  expect(result("risk-to-reward", {target:"230",stop:"260"})).toContain("1 : 2.00");
  expect(result("trading-pnl")).toContain("76.00");
  expect(result("trading-pnl",{buy:"105",sell:"100"})).toContain("-₹124.00");
  expect(() => result("position-sizing", {stop:"250"})).toThrow();
  expect(() => result("risk-to-reward", {target:"240"})).toThrow();
  expect(() => result("compound-interest", {rate:"1e300"})).toThrow();
  expect(() => result("trading-pnl", {quantity:"1.5"})).toThrow();
  expect(() => result("cagr", {end:""})).toThrow();
});

test("public catalogue is readable without JavaScript and matches sitemap and metadata", async ({ browser, baseURL, request }) => {
  test.setTimeout(180_000);
  const context = await browser.newContext({ javaScriptEnabled:false, baseURL });
  const page = await context.newPage();
  const sitemap = await (await request.get("/sitemap.xml")).text();
  const robots = await (await request.get("/robots.txt")).text();
  expect(robots).toContain("Allow: /");
  expect(robots).toContain("Sitemap: https://stoxsim.com/sitemap.xml");
  expect(sitemap).not.toMatch(/\/(billing|settings|admin)\b/);
  expect(articles.length).toBeGreaterThanOrEqual(15);
  expect(new Set(articles.map(a=>a.slug)).size).toBe(articles.length);
  expect(calculators).toHaveLength(6);
  const titles = new Set<string>();
  for (const path of ["/academy", "/calculators", "/about", "/contact", "/support",
    ...articles.map(a => "/academy/" + a.slug), ...calculators.map(c => "/calculators/" + c.slug)]) {
    expect(sitemap).toContain("<loc>https://stoxsim.com" + path + "</loc>");
    expect((await page.goto(path))?.status()).toBe(200);
    await expect(page.getByRole("main").getByRole("heading", {level:1})).toBeVisible();
    await expect(page.locator("link[rel=canonical]")).toHaveAttribute("href", "https://stoxsim.com" + path);
    await expect(page.locator("meta[name=description]")).toHaveAttribute("content", /\S/);
    titles.add(await page.title());
    if (path.startsWith("/academy/")) {
      const a = articles.find(a => path.endsWith("/" + a.slug))!;
      await expect(page.getByText(a.sections[1].text, {exact:true})).toBeVisible();
      await expect(page.getByRole("link", {name:a.source[0], exact:true})).toHaveAttribute("href", a.source[1]);
      const schemas = await page.locator('script[type="application/ld+json"]').allTextContents();
      expect(schemas.map(s => JSON.parse(s))).toContainEqual(expect.objectContaining({"@type":"Article",headline:a.title}));
    }
  }
  expect(titles.size).toBe(5 + articles.length + calculators.length);
  await context.close();
});

test("keyboard users can calculate on a narrow viewport and recover from invalid stops", async ({page}) => {
  await page.setViewportSize({width:360,height:760});
  await page.goto("/calculators/position-sizing");
  await page.keyboard.press("Tab");
  await expect(page.getByText("Skip to main content")).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("main")).toBeFocused();
  const stop = page.getByLabel("Planned stop price (₹)");
  await stop.fill("251");
  await page.getByRole("button",{name:"Calculate"}).click();
  await expect(page.getByRole("status")).toContainText("below the entry");
  await stop.fill("240");
  await stop.press("Enter");
  await expect(page.getByRole("status")).toContainText("32 whole shares");
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

test("verification is passive and protected, empty and error screens cannot load ad scripts", async ({request}) => {
  const adHost = /adsbygoogle|googlesyndication\.com|doubleclick\.net/i;
  expect((await (await request.get("/ads.txt")).text()).trim()).toBe("google.com, pub-7913919988713912, DIRECT, f08c47fec0942fa0");
  for (const path of ["/", "/forgot-password", "/google-sign-in/register", "/billing", "/stocks/NSE/TEST", "/status", "/rewards", "/academy/black-monday", "/academy/no-such-lesson", "/calculators/no-such-tool", "/no-such-page"]) {
    const r = await request.get(path);
    const body = await r.text();
    expect(body).not.toMatch(adHost);
    expect(r.headers()["content-security-policy"]).not.toMatch(adHost);
    if (path === "/") expect(body).toContain("ca-pub-7913919988713912");
    if (path.includes("no-such")) expect(r.status()).toBe(404);
  }
});
