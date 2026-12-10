import {test,expect} from "@playwright/test";
import {publicFeatures,featureHref} from "../app/lib/public-features";
test("public feature pages are accessible without JavaScript and canonical",async({browser,baseURL,request})=>{test.setTimeout(120000);const context=await browser.newContext({baseURL,javaScriptEnabled:false,viewport:{width:360,height:760}});try{const page=await context.newPage();const sitemap=await (await request.get("/sitemap.xml")).text();await page.goto("/");await expect(page.getByRole("heading",{name:"Paper Trade Like Never Before."})).toBeVisible();for(const f of publicFeatures){const path=featureHref(f.slug);await expect(page.locator(`a[href="${path}"]`).first()).toBeAttached();expect(sitemap).toContain("https://stoxsim.com"+path);expect((await page.goto(path))?.status()).toBe(200);await expect(page.getByRole("heading",{level:1})).toHaveText(f.title);await expect(page.locator("link[rel=canonical]")).toHaveAttribute("href","https://stoxsim.com"+path);await expect(page.getByText(f.example,{exact:true})).toBeVisible();expect(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)).toBe(true);await page.goto("/");}expect((await page.goto("/features/not-a-feature"))?.status()).toBe(404);}finally{await context.close();}});
test("private workspaces are not indexable", async ({ browser, baseURL }) => {
  // Inspect the server-rendered document a crawler receives, before the
  // unauthenticated client redirects to the intentionally indexable homepage.
  const context = await browser.newContext({ baseURL, javaScriptEnabled: false });
  try {
    const page = await context.newPage();
    for (const path of ["/finwiz", "/scenario-lab", "/journal", "/markets/derivatives", "/competitions", "/learn", "/billing", "/settings"]) {
      await test.step(path, async () => {
        const response = await page.goto(path);
        expect(response?.status(), path).toBe(200);
        expect(new URL(page.url()).pathname).toBe(path);
        await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
      });
    }
    await page.goto("/");
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /^index,\s*follow$/);
  } finally {
    await context.close();
  }
});
