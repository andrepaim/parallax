// Checks the page in a real browser against an invented story. Start it first with: cd server && node dist/test/demo.js 4801
// Usage: PLAYWRIGHT=/path/to/node_modules/playwright-core CHROME=/path/to/chrome node tests/browser/check-page.mjs [port] [screenshot folder]
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import assert from 'node:assert/strict';
const {chromium} = createRequire(import.meta.url)(process.env.PLAYWRIGHT || 'playwright-core');
const base = process.env.PARALLAX_TEST_URL || `http://127.0.0.1:${process.argv[2] || 4801}`, shots = process.argv[3];
const browser = await chromium.launch(process.env.CHROME ? {executablePath: process.env.CHROME} : {});
const problems = [];
let switching;
const rehearsal = base === 'https://127.0.0.1:4843';
const example = name => JSON.parse(readFileSync(new URL('../contracts/' + name + '.json', import.meta.url)));

async function open(options) {
  const context = await browser.newContext({ignoreHTTPSErrors: rehearsal, viewport: {width: 1280, height: 900}, ...options});
  const page = await context.newPage();
  page.setDefaultTimeout(5000);
  page.on('pageerror', e => problems.push(String(e)));
  page.on('console', m => {
    // An in-flight refresh from the old session can race with the cookie change.
    if (page === switching && /status of 409/.test(m.text()) && m.location().url.startsWith(base + '/api/v1/')) return;
    if (m.type() === 'error' && !/fonts\.g|ERR_|status of 40[014]/.test(m.text())) problems.push(m.text()); });
  if (!shots) await page.route('https://fonts.googleapis.com/**', route => route.abort());
  if (rehearsal) {
    await page.goto(base + '/sign-in.html');
    await page.getByRole('link', {name: 'Sign in with Google'}).click();
    await page.waitForSelector('.row');
  } else {
    await page.goto(base);
    await page.waitForSelector('.row');
  }
  return page;
}
const shot = (page, name) => shots ? page.screenshot({path: `${shots}/${name}.png`, fullPage: !['light-overview', 'mobile-overview', 'mobile-web-answer'].includes(name)}) : null;
const wide = page => page.evaluate(() => document.documentElement.scrollWidth - innerWidth);

async function checkToolbar(page) {
  const colors = await page.evaluate(() => {
    const tags = [...document.querySelectorAll('meta[name="theme-color"]')].filter(tag => matchMedia(tag.media).matches);
    const rgb = getComputedStyle(document.body).backgroundColor.match(/\d+/g);
    const background = '#' + rgb.map(value => Number(value).toString(16).padStart(2, '0')).join('');
    return {active: tags.map(tag => tag.content), background};
  });
  assert.deepEqual(colors.active, [colors.background], 'browser toolbar follows the page background');
}

// Drop the reply *after* the server committed. A retry must reuse the UUID.
async function dropFirst(page, path) {
  const ids = [];
  await page.route(base + '/api/v1/' + path, async route => {
    ids.push(route.request().postDataJSON().requestId);
    if (ids.length > 1) return route.continue();
    await route.fetch();
    await route.abort();
  });
  return () => {
    assert.match(ids[0], /^[0-9a-f-]{36}$/);
    assert.deepEqual(ids, [ids[0], ids[0]]);
  };
}

try {
  for (const [name, options] of Object.entries({light: {}, dark: {colorScheme: 'dark'}, narrow: {viewport: {width: 380, height: 800}}})) {
    const page = await open(options);
    await checkToolbar(page);
    if (name === 'narrow') {
      await page.emulateMedia({colorScheme: 'dark'});
      await checkToolbar(page);
      await page.emulateMedia({colorScheme: 'light'});
      await checkToolbar(page);
    }
    assert.ok(await wide(page) <= 0, `${name}: the desk scrolls sideways`);
    let other;
    if (name === 'light') {
      const rows = (await (await page.request.get(base + '/api/v1/desk')).json()).rows;
      const sample = example('desk').rows[0];
      assert.equal(rows.find(r => r.id === sample.id).headline, sample.headline);
      other = await open({viewport: {width: 380, height: 800}});
      await other.goto(base + '/?url=https%3A%2F%2Fexample.org%2Fshare');
      await other.waitForSelector('.row .fresh');
      assert.equal(await other.locator('#field').inputValue(), 'https://example.org/share');
      assert.equal(new URL(other.url()).search, '');
      assert.equal(await other.locator('.row').count(), 3);
      assert.equal(await other.evaluate(async () => (await (await fetch('/manifest.webmanifest')).json()).share_target.method), 'GET');
    }
    await shot(page, `${name}-desk`);
    await page.goto(base + '/#/story/quarry'); await page.waitForSelector('.overview');
    await checkToolbar(page);
    const tab = name => page.locator('#tabs').getByRole('button', {name, exact: true}).click();
    assert.equal(await page.locator('#tabs [aria-pressed=true]').innerText(), 'Overview');
    assert.ok(await wide(page) <= 0, name + ': the overview scrolls sideways');
    assert.match(await page.locator('.intro').innerText(), /moved its database/);
    const latest = page.locator('.overview section', {hasText: 'Latest developments'});
    assert.equal(await latest.locator('.development').count(), 3);
    assert.match(await latest.locator('.development').first().innerText(), /A foundation adopts the fork/);
    assert.doesNotMatch(await latest.innerText(), /Quarry 5 is due/);
    assert.match(await page.locator('.overview').innerText(), /Where things stand[\s\S]*Versions up to 4.8[\s\S]*Coming up[\s\S]*Quarry 5 is due[\s\S]*What’s still unclear/);
    await shot(page, name + '-overview');
    await page.locator('.intro .cite').first().click();
    assert.match(await page.locator('#sheet mark').first().innerText(), /may not be offered/);
    await page.keyboard.press('Escape');
    if (name === 'light') {
      await page.setViewportSize({width: 390, height: 844});
      const toggle = page.locator('.recap-toggle');
      assert.match(await page.locator('#updates').innerText(), /foundation adopts[\s\S]*Ada Lindqvist/);
      await shot(page, 'mobile-overview');
      await toggle.click();
      assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
      assert.equal(await toggle.locator('.badge').innerText(), '2');
      assert.equal(await page.locator('#updates').isVisible(), false);
      await tab('Positions'); await tab('Overview');
      assert.equal(await toggle.getAttribute('aria-expanded'), 'false', 'collapse survives tab changes');
      await shot(page, 'mobile-collapsed');
      await toggle.click();
      await page.getByRole('button', {name: 'Mark as read'}).click();
      assert.match(await page.locator('.recap').innerText(), /caught up/);
      assert.equal(await page.locator('.development.isnew').count(), 0);
      await page.locator('.recap').getByRole('button', {name: 'Undo'}).click();
      assert.equal(await page.locator('.development.isnew').count(), 1);
      await page.setViewportSize({width: 1280, height: 900});
    } else assert.equal(await page.locator('.recap').count(), 0);
    await tab('Discussion');
    assert.match(await page.locator('.discussion').innerText(), /never count as sources[\s\S]*Hacker News/);
    await tab('Overview');
    await page.getByRole('button', {name: 'Full timeline'}).click();
    await page.waitForSelector('.spine');
    assert.equal(await page.locator('.spine > div').count(), 4);
    assert.match(await page.locator('.spine > div').first().innerText(), /Quarry 5 is due/);
    // The first visit marks the story as seen, so yellow is there once and gone the next time.
    const first = name === 'light';
    assert.equal(await page.locator('.fresh').count(), first ? 1 : 0, `${name}: new items`);
    if (first) assert.match(await page.locator('.fresh').innerText(), /^2 new since/);
    assert.equal(await page.locator('.spine > .isnew').count(), first ? 1 : 0);
    assert.match(await page.locator('.spine .pin').innerText(), /You saved a post here/);

    if (other) {
      await other.locator('.row .fresh').waitFor({state: 'detached'});
    }
    await page.locator('.pv').nth(1).click(); await page.locator('.pv').nth(1).and(page.locator('[aria-pressed=true]')).waitFor();
    assert.equal(await page.locator('.spine > .dim').count(), 3, 'following a position dims the rest');
    assert.equal(await page.evaluate(() => document.activeElement.className.includes('pv')), true, 'focus stays on the position');
    await page.locator('.pv').nth(1).click(); await page.locator('.pv').nth(1).and(page.locator('[aria-pressed=false]')).waitFor();

    await page.getByRole('button', {name: /A foundation adopts the fork/}).click();
    await page.locator('#sheet .reads').waitFor(); assert.deepEqual(await page.locator('#sheet .reads a').allInnerTexts(), ['Commons Foundation'], 'an article that only mentions it is not offered');
    assert.match(await page.locator('#sheet .relate').innerText(), /How it relates to the post you saved\s+Tomas Reyk[\s\S]*From openletter, commons/);
    assert.equal(await page.locator('#sheet mark').first().isVisible(), false, 'the quotes start closed'); await shot(page, `${name}-item`);
    await page.locator('#sheet summary').click();
    assert.match(await page.locator('#sheet mark').first().innerText(), /OpenQuarry joins the Commons Foundation/);
    assert.match(await page.locator('#sheet').innerText(), /<img src=x/, 'source text is shown as text');
    assert.equal(await page.locator('#sheet img').count(), 0);
    assert.deepEqual(await page.locator('#sheet .chip').allInnerTexts(), ['Only for the date', 'Mentioned in passing'], 'weak quotes are marked');
    await shot(page, `${name}-panel`);
    await page.getByRole('button', {name: 'Close'}).click();

    await page.getByRole('button', {name: /Quarry 5 is due/}).click(); await page.waitForSelector('#sheet .relate');
    assert.match(await page.locator('#sheet .reads').innerText(), /Quarry 5 release plan <b>\s+quarrylabs, 10 Dec 2026, official record, found by a search, not read by Parallax/);
    assert.match(await page.locator('#sheet .relate').innerText(), /shows a direct connection/); await shot(page, `${name}-passing`);
    await page.getByRole('button', {name: 'Close'}).click();

    await page.getByRole('button', {name: 'Positions'}).click();
    assert.equal(await page.locator('.pos').count(), 3);
    assert.match(await page.locator('.pos').first().innerText(), /1 source, plus 2 comments/);
    assert.match(await page.locator('.vs').innerText(), /12%[\s\S]*40%/);
    assert.ok(await wide(page) <= 0, `${name}: the story scrolls sideways`);
    await shot(page, `${name}-positions`);
    await page.getByRole('button', {name: 'Timeline'}).click();
    await shot(page, `${name}-timeline`);
    await tab('Sources');
    assert.match(await page.locator('.list').innerText(), /Build Weekly/);
    if (other) {
      if (rehearsal) {
        await page.goto(base);
        await page.getByRole('button', {name: 'Settings'}).click();
        await page.getByText('Signed in as demo@gmail.com').waitFor();
        await page.getByRole('button', {name: 'Sign out', exact: true}).click();
        await other.waitForURL('**/sign-in.html', {timeout: 10000});
        await page.getByRole('button', {name: 'Close'}).click();
      }
      await other.context().close();
    }
    await page.context().close();
  }

  const page = await open({});
  await page.goto(base + '/#/story/talk'); await page.waitForSelector('.overview');
  assert.match(await page.locator('main').innerText(), /No reporting on this was found yet\. These positions come from the discussion/);
  assert.equal(await page.locator('#tabs [data-key=layouttimeline]').count(), 0);
  await page.getByRole('button', {name: 'Positions'}).click();
  const columns = () => page.locator('.cols').evaluate(e => getComputedStyle(e).gridTemplateColumns.split(' ').length);
  assert.equal(await columns(), 2); await page.setViewportSize({width: 500, height: 900}); assert.equal(await columns(), 1, 'columns follow the window'); await page.setViewportSize({width: 1280, height: 900});
  await page.goto(base + '/#/story/quarry'); await page.waitForSelector('.overview');
  await page.locator('.overview .sum').click();
  assert.match(await page.locator('#sheet mark').innerText(), /may not be offered as a competing hosted service/, 'the summary shows its support');
  await page.getByRole('button', {name: 'Close'}).click();
  // A double-click selects a word for a dictionary and opens nothing. A single click still opens the panel.
  const word = async (locator, text) => {
    await page.evaluate(() => getSelection().removeAllRanges()); await page.waitForTimeout(900); await locator.scrollIntoViewIfNeeded();
    const at = await locator.evaluate((el, text) => { const walk = document.createTreeWalker(el, NodeFilter.SHOW_TEXT); for (let n; n = walk.nextNode();) { const i = n.data.indexOf(text); if (i < 0) continue; const r = document.createRange(); r.setStart(n, i); r.setEnd(n, i + text.length); const b = r.getBoundingClientRect(); return [b.x + b.width / 2, b.y + b.height / 2]; } }, text);
    await page.mouse.dblclick(...at); await page.waitForTimeout(450);
    assert.equal((await page.evaluate(() => getSelection().toString())).trim(), text);
  };
  for (const [selector, text] of [['.overview .sum', 'database'], ['.ev b', 'Quarry'], ['.say .quote', 'commons'], ['.pv .st', 'development']]) {
    if (selector === '.ev b') await page.getByRole('button', {name: 'Timeline', exact: true}).click();
    await word(page.locator(selector, {hasText: text}).first(), text);
    assert.equal(await page.locator('#sheet[open]').count(), 0, `${selector}: a double-click opens nothing`);
  }
  assert.equal(await page.locator('.pv[aria-pressed=true]').count(), 0);
  await page.getByRole('button', {name: 'Overview'}).click();
  await page.locator('.overview .sum').click(); await page.locator('#sheet mark').waitFor();
  await word(page.locator('#sheet mark'), 'competing');
  assert.equal(await page.evaluate(() => { const card = document.body.appendChild(document.createElement('i')); card.style.cssText = 'position:fixed;z-index:9;right:20px;top:20px;width:9px;height:9px'; const top = document.elementFromPoint(innerWidth - 25, 25) === card; card.remove(); return top; }), true, 'a dictionary card can lie over the panel');
  await page.keyboard.press('Escape'); assert.equal(await page.locator('#sheet[open]').count(), 1, 'the first Escape belongs to the word');
  await page.keyboard.press('Escape'); assert.equal(await page.locator('#sheet[open]').count(), 0);
  assert.equal(await page.evaluate(() => document.activeElement.className), 'sum', 'focus returns to where it was');
  await page.keyboard.press('Enter'); await page.locator('#sheet mark').waitFor(); await page.locator('#scrim').click({position: {x: 5, y: 5}}); assert.equal(await page.locator('#sheet[open]').count(), 0);

  assert.equal(await page.locator('html[data-api=v1]').count(), 1);
  const askedOnce = await dropFirst(page, 'story/quarry/ask');
  const box = page.getByRole('textbox', {name: 'Ask about this story'});
  await page.setViewportSize({width: 390, height: 844});
  const dock = page.locator('.ask-dock button');
  // Closing the source panel reloads the story. Take both measurements in one
  // frame so the refresh cannot replace the button between lookup and layout.
  const bounds = await page.waitForFunction(() => {
    const button = document.querySelector('.ask-dock button');
    if (!button?.offsetHeight) return false;
    scrollTo(0, 0);
    const before = button.getBoundingClientRect().top;
    scrollTo(0, 350);
    return {before, after: button.getBoundingClientRect().top, scroll: scrollY};
  });
  const {before: initialTop, after: scrolledTop, scroll} = await bounds.jsonValue();
  assert.ok(scroll > 0 && initialTop > 0 && initialTop < 844);
  assert.equal(scrolledTop, initialTop);
  await dock.click(); await page.locator('#ask-body').waitFor();
  const webSearch = page.getByRole('checkbox', {name: 'Search the web if needed'});
  assert(await webSearch.isChecked());
  await webSearch.uncheck();
  await shot(page, 'mobile-ask');
  await page.locator('.suggest').first().click();
  assert.equal(await box.inputValue(), 'What changed most recently?');
  await page.keyboard.press('Escape');
  assert.equal(await page.evaluate(() => scrollY), scroll, 'closing Ask keeps the reading position');
  await dock.click();
  assert.equal(await webSearch.isChecked(), false);
  assert.equal(await box.inputValue(), 'What changed most recently?', 'closing Ask preserves the draft');
  await box.fill('What did contributors ask for?'); await page.keyboard.press('Enter'); await page.keyboard.press('Enter'); // The second is ignored.
  await page.waitForSelector('.asked .work'); await box.fill('And the weather'); // An answer arrives while the next question is typed.
  await page.waitForSelector('.asked li');
  askedOnce();
  assert.equal(await box.inputValue(), 'And the weather'); assert.equal(await box.evaluate(e => e === document.activeElement && e.selectionStart), 15);
  assert.equal(await page.locator('.asked').count(), 1, 'one question, however often Enter is pressed');
  assert.equal(await page.locator('.asked li').count(), 2, 'a statement without a source is left out');
  assert.match(await page.locator('.asked li').first().innerText(), /reverse the decision[\s\S]*We, 212 contributors|To the board/); assert.match(await page.locator('.asked li').nth(1).innerText(), /Discussion/);
  await page.keyboard.press('Escape');
  await page.setViewportSize({width: 1280, height: 260}); await page.locator('.asked li button').first().click(); await page.locator('#sheet mark').first().waitFor(); assert.equal(await page.locator('#sheet mark').count(), 2); assert.ok(await page.locator('#sheet').evaluate(e => { e.scrollTop = 9999; return e.scrollTop > 0; }), 'a long panel scrolls'); await page.setViewportSize({width: 1280, height: 900}); await shot(page, 'answer-panel'); await page.keyboard.press('Escape');
  await page.getByRole('button', {name: 'Ask', exact: true}).click();
  await page.waitForSelector('text=the weather on the day'); assert.equal(await box.inputValue(), '');
  await shot(page, 'answers');
  assert.equal(await webSearch.isChecked(), false);
  await webSearch.check();
  await page.locator('.asked').first().getByRole('button', {name: 'Ask again'}).focus(); await page.keyboard.press('Enter'); await page.waitForSelector('.asked .work'); await page.waitForSelector('.asked .work', {state: 'detached'});
  assert.equal(await page.evaluate(() => document.activeElement.tagName), 'SUMMARY', 'asking again keeps the focus');
  const addition = page.locator('.asked li button', {hasText: 'From the web'});
  assert.match(await addition.innerText(), /It rained[\s\S]*weather.example/);
  assert.equal(await page.getByText('the weather on the day', {exact: false}).count(), 0);
  await addition.click();
  await page.locator('#sheet mark').waitFor();
  assert.equal(await page.locator('#sheet mark').innerText(), 'The station recorded rain throughout the afternoon.');
  assert.equal(await page.locator('#sheet a').getAttribute('href'), 'https://weather.example/archive');
  await page.keyboard.press('Escape');
  await page.setViewportSize({width: 380, height: 800});
  await dock.click();
  await addition.waitFor();
  assert.ok(await wide(page) <= 0);
  await shot(page, 'mobile-web-answer');
  await page.keyboard.press('Escape');
  await page.setViewportSize({width: 1280, height: 900});
  await page.setViewportSize({width: 380, height: 800}); assert.ok(await wide(page) <= 0, 'answers scroll sideways'); await shot(page, 'answers-narrow'); await page.setViewportSize({width: 1280, height: 900});
  await page.locator('.asked').first().getByRole('button', {name: 'Remove'}).click(); await page.waitForFunction(() => document.querySelectorAll('.asked').length === 1);
  await page.goto(base); await page.waitForSelector('.row'); await page.goto(base + '/#/story/quarry'); await page.waitForSelector('.asked');
  assert.equal(await page.locator('.asked[open]').count(), 0, 'earlier answers start closed');
  await page.goto(base + '/#/story/closed'); await page.locator('textarea').fill('A long text that must not be lost.');
  await page.getByRole('link', {name: 'Desk'}).click(); await page.waitForSelector('.row'); await page.locator('.row a', {hasText: 'reddit.com'}).click(); await page.waitForSelector('textarea');
  assert.equal(await page.locator('textarea').inputValue(), 'A long text that must not be lost.', 'a draft survives redraws');
  await page.getByRole('link', {name: 'Desk'}).click(); await page.getByRole('button', {name: 'Settings'}).click();
  await page.locator('#sheet input').fill('9999');
  assert.match(await page.locator('#sheet').innerText(), /AI requests in 24 hours: \d+/);
  await page.getByRole('button', {name: 'Save search limit'}).click();
  assert.match(await page.locator('#sheet [role=alert]').innerText(), /whole number from 0 to 2000/, 'errors show inside the panel');
  await page.locator('#sheet input').fill('201');
  await page.getByRole('button', {name: 'Save search limit'}).click();
  await page.waitForSelector('text=Settings saved.');
  await page.goto(base + '/#/story/missing'); await page.waitForSelector('text=no longer on the desk'); await page.waitForSelector('.row');
  const savedOnce = await dropFirst(page, 'save');
  await page.evaluate(() => { const data = new DataTransfer(); data.setData('text', 'Porto Claro voted to close its centre to cars. The rule starts in May next year.'); document.body.dispatchEvent(new ClipboardEvent('paste', {clipboardData: data, bubbles: true, cancelable: true})); });
  await page.waitForSelector('text=Saved 1 story.');
  savedOnce();
  assert.equal(await page.locator('.row').count(), 4);
  await page.getByRole('button', {name: 'Undo'}).click();
  await page.waitForFunction(() => document.querySelectorAll('.row').length === 3);
  // Stories can be removed from the list, and one Undo brings back all that were just removed.
  const names = () => page.locator('.row h4').allInnerTexts(), before = await names(), removes = page.locator('.row').getByRole('button', {name: /^Remove /});
  await removes.first().dblclick(); await page.waitForSelector('text=Story removed.'); await page.waitForTimeout(400);
  assert.deepEqual(await names(), before.slice(1), 'a double-click removes one story');
  await removes.first().focus(); await page.keyboard.press('Enter'); await page.waitForSelector('text=2 stories removed.');
  await page.waitForFunction(() => document.querySelectorAll('.row').length === 1 && document.activeElement.dataset.key?.startsWith('remove'));
  await shot(page, 'removed');
  await page.getByRole('button', {name: 'Undo'}).click(); await page.waitForFunction(() => document.querySelectorAll('.row').length === 3);
  assert.deepEqual(await names(), before);
  await page.goto(base + '/#/story/talk'); await page.getByRole('button', {name: 'Remove this story'}).click(); await page.waitForFunction(() => document.querySelectorAll('.row').length === 2);
  await page.getByRole('button', {name: 'Undo'}).click(); await page.waitForFunction(() => document.querySelectorAll('.row').length === 3);
  await page.locator('#field').fill('https://x.com/tomasreyk/status/2063381?s=20'); await page.keyboard.press('Enter');
  await page.waitForSelector('.overview'); assert.match(page.url(), /story\/quarry$/, 'a saved link opens its story');
  await page.goto(base); await page.locator('#field').fill('https://x.com/tomasreyk'); await page.keyboard.press('Enter');
  await page.waitForSelector('text=Paste the link to one X post');
  await page.goto(base + '/#/story/closed'); await page.waitForSelector('textarea'); await shot(page, 'closed');
  assert.match(await page.locator('main').innerText(), /Reddit didn’t let Parallax open this thread/);
  if (rehearsal) {
    await page.goto(base);
    await page.getByRole('button', {name: 'Settings'}).click();
    // Replace the cookie from another tab while this one has private state.
    const next = await page.context().newPage();
    const login = await next.request.get(base + '/api/v1/auth/google', {maxRedirects: 0});
    const url = new URL(login.headers().location, base);
    url.searchParams.set('code', 'second.' + url.searchParams.get('code'));
    switching = page;
    await next.goto(url.href);
    await next.waitForSelector('#field', {timeout: 5000});
    await page.waitForURL('**/sign-in.html');
    assert.equal(await next.locator('.row').count(), 0);
    assert.equal(await next.locator('#field').inputValue(), '');
    await next.getByRole('button', {name: 'Settings'}).click();
    await next.getByText('Signed in as second@gmail.com').waitFor({timeout: 5000});
    assert.equal(await next.locator('#sheet input').inputValue(), '200');
    await next.getByRole('button', {name: 'Sign out of Parallax'}).click();
    await next.waitForURL('**/sign-in.html');
    await page.waitForURL('**/sign-in.html');
  }
  assert.deepEqual(problems, []);
  console.log('Page checks passed.');
} finally { await browser.close(); }
