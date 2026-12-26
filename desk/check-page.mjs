// Checks the page in a real browser against an invented story. Start it first with: ./gradlew demo -Pport=4799
// Usage: PLAYWRIGHT=/path/to/node_modules/playwright-core CHROME=/path/to/chrome node check-page.mjs [port] [screenshot folder]
import {createRequire} from 'node:module';
import assert from 'node:assert/strict';
const {chromium} = createRequire(import.meta.url)(process.env.PLAYWRIGHT || 'playwright-core');
const base = `http://127.0.0.1:${process.argv[2] || 4799}`, shots = process.argv[3];
const browser = await chromium.launch(process.env.CHROME ? {executablePath: process.env.CHROME} : {});
const problems = [];

async function open(options) {
  const context = await browser.newContext({viewport: {width: 1280, height: 900}, ...options});
  const page = await context.newPage();
  page.setDefaultTimeout(5000);
  page.on('pageerror', e => problems.push(String(e)));
  page.on('console', m => { if (m.type() === 'error' && !/fonts\.g|ERR_|status of 40[04]/.test(m.text())) problems.push(m.text()); });
  await page.goto(base); await page.waitForSelector('.row');
  return page;
}
const shot = (page, name) => shots ? page.screenshot({path: `${shots}/${name}.png`, fullPage: true}) : null;
const wide = page => page.evaluate(() => document.documentElement.scrollWidth - innerWidth);

try {
  for (const [name, options] of Object.entries({light: {}, dark: {colorScheme: 'dark'}, narrow: {viewport: {width: 380, height: 800}}})) {
    const page = await open(options);
    assert.ok(await wide(page) <= 0, `${name}: the desk scrolls sideways`);
    await shot(page, `${name}-desk`);
    await page.goto(base + '/#/story/quarry'); await page.waitForSelector('.spine');
    assert.equal(await page.locator('.spine > div').count(), 4);
    assert.match(await page.locator('.spine > div').first().innerText(), /Quarry 5 is due/);
    // The first visit marks the story as seen, so yellow is there once and gone the next time.
    const first = name === 'light';
    assert.equal(await page.locator('.fresh').count(), first ? 1 : 0, `${name}: new items`);
    if (first) assert.match(await page.locator('.fresh').innerText(), /^2 new since/);
    assert.equal(await page.locator('.spine > .isnew').count(), first ? 1 : 0);
    assert.match(await page.locator('.spine .pin').innerText(), /You saved a post here/);

    await page.locator('.pv').nth(1).click();
    assert.equal(await page.locator('.pv').nth(1).getAttribute('aria-pressed'), 'true');
    assert.equal(await page.locator('.spine > .dim').count(), 3, 'following a position dims the rest');
    assert.equal(await page.evaluate(() => document.activeElement.className.includes('pv')), true, 'focus stays on the position');
    await page.locator('.pv').nth(1).click();

    await page.getByRole('button', {name: /A foundation adopts the fork/}).click();
    assert.match(await page.locator('#sheet mark').first().innerText(), /OpenQuarry joins the Commons Foundation/);
    assert.match(await page.locator('#sheet').innerText(), /<img src=x/, 'source text is shown as text');
    assert.equal(await page.locator('#sheet img').count(), 0);
    await shot(page, `${name}-panel`);
    await page.getByRole('button', {name: 'Close'}).click();

    await page.getByRole('button', {name: 'Positions'}).click();
    assert.equal(await page.locator('.pos').count(), 3);
    assert.match(await page.locator('.pos').first().innerText(), /1 source, plus 2 comments/);
    assert.match(await page.locator('.vs').innerText(), /12%[\s\S]*40%/);
    assert.ok(await wide(page) <= 0, `${name}: the story scrolls sideways`);
    await shot(page, `${name}-positions`);
    await page.getByRole('button', {name: 'Timeline'}).click();
    await page.locator('summary').click();
    assert.match(await page.locator('.list').innerText(), /Build Weekly/);
    await shot(page, `${name}-timeline`);
    await page.context().close();
  }

  const page = await open({});
  await page.goto(base + '/#/story/talk'); await page.waitForSelector('.pos');
  assert.match(await page.locator('main').innerText(), /No reporting on this was found yet\. These positions come from the discussion/);
  const columns = () => page.locator('.cols').evaluate(e => getComputedStyle(e).gridTemplateColumns.split(' ').length);
  assert.equal(await columns(), 2); await page.setViewportSize({width: 500, height: 900}); assert.equal(await columns(), 1, 'columns follow the window'); await page.setViewportSize({width: 1280, height: 900});
  await page.goto(base + '/#/story/quarry'); await page.waitForSelector('.spine');
  await page.locator('.top .sum').click();
  assert.match(await page.locator('#sheet mark').innerText(), /may not be offered as a competing hosted service/, 'the summary shows its support');
  await page.getByRole('button', {name: 'Close'}).click();
  await page.goto(base + '/#/story/closed'); await page.locator('textarea').fill('A long text that must not be lost.');
  await page.getByRole('link', {name: 'Desk'}).click(); await page.waitForSelector('.row'); await page.locator('.row a', {hasText: 'reddit.com'}).click(); await page.waitForSelector('textarea');
  assert.equal(await page.locator('textarea').inputValue(), 'A long text that must not be lost.', 'a draft survives redraws');
  await page.getByRole('link', {name: 'Desk'}).click(); await page.getByRole('button', {name: 'Settings'}).click();
  await page.locator('#sheet input').first().fill('9999'); await page.getByRole('button', {name: 'Save limits'}).click();
  assert.match(await page.locator('#sheet [role=alert]').innerText(), /whole number from 0 to 2000/, 'errors show inside the panel');
  await page.getByRole('button', {name: 'Close'}).click();
  await page.goto(base + '/#/story/missing'); await page.waitForSelector('text=no longer on the desk'); await page.waitForSelector('.row');
  await page.evaluate(() => { const data = new DataTransfer(); data.setData('text', 'Porto Claro voted to close its centre to cars. The rule starts in May next year.'); document.body.dispatchEvent(new ClipboardEvent('paste', {clipboardData: data, bubbles: true, cancelable: true})); });
  await page.waitForSelector('text=Saved 1 story.');
  assert.equal(await page.locator('.row').count(), 4);
  await page.getByRole('button', {name: 'Undo'}).click();
  await page.waitForFunction(() => document.querySelectorAll('.row').length === 3);
  await page.locator('#field').fill('https://x.com/tomasreyk/status/2063381?s=20'); await page.keyboard.press('Enter');
  await page.waitForSelector('.spine'); assert.match(page.url(), /story\/quarry$/, 'a saved link opens its story');
  await page.goto(base); await page.locator('#field').fill('https://x.com/tomasreyk'); await page.keyboard.press('Enter');
  await page.waitForSelector('text=Paste the link to one X post');
  await page.goto(base + '/#/story/closed'); await page.waitForSelector('textarea'); await shot(page, 'closed');
  assert.match(await page.locator('main').innerText(), /Reddit didn’t let Parallax open this thread/);
  assert.deepEqual(problems, []);
  console.log('Page checks passed.');
} finally { await browser.close(); }
