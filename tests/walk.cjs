// Optional live walk after launch@host. Supply the local URL and, optionally, an output folder.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
const path = require("node:path");

async function walk() {
  const url = new URL(process.argv[2]);
  assert.ok(["localhost", "127.0.0.1"].includes(url.hostname));
  const browser = await chromium.launch();
  const sizes = {phone: [390, 844], tablet: [768, 1024], laptop: [1280, 800], desktop: [1440, 960]};
  try {
    for (const [name, [width, height]] of Object.entries(sizes)) {
      const page = await browser.newPage({viewport: {width, height}, ignoreHTTPSErrors: true});
      const errors = [];
      page.on("pageerror", error => errors.push(error.message));
      await page.goto(url.href);
      await page.locator("#routes[aria-pressed=true]").waitFor({timeout: 8000});
      for (const [id, phrase] of [
        ["routes", "Express buses are excluded"], ["cost", "spend up to $2 million"],
        ["target", "No matching passage"], ["routes", "Express buses are excluded"]
      ]) {
        await page.locator("#" + id).click();
        await page.locator("#" + id + "[aria-pressed=true]").waitFor({timeout: 3000});
        assert.equal(await page.locator("button[aria-pressed=true]").count(), 1);
        const panel = page.locator(".sources:visible");
        assert.equal(await panel.count(), 1);
        assert.equal(await panel.locator("article").count(), 3);
        const text = await panel.innerText();
        assert.ok(text.includes(phrase), name + " " + id);
        if (id === "target") {
          assert.ok(text.includes("pilot’s target"));
          assert.ok(!text.includes("spend up to"));
        }
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        if (process.argv[3] && id === "cost") {
          await page.screenshot({path: path.join(process.argv[3], name + ".png"), fullPage: true});
        }
      }
      assert.deepEqual(errors, []);
      console.log("accept-compare", name, "passed");
      await page.close();
    }
  } finally {
    await browser.close();
  }
}
walk().catch(error => { console.error(error); process.exitCode = 1; });
