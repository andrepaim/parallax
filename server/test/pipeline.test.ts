import { test, type TestContext } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { setTimeout as sleep } from "node:timers/promises";
import { publicQuery } from "../src/analysis.js";
import { Codex, parseOutput, type Ask } from "../src/codex.js";
import { source, storedStory } from "../src/model.js";
import type { Replies } from "../src/replies.js";
import { Monid } from "../src/monid.js";
import { approved, extract, date, xPost } from "../src/readers.js";
import { Mutations } from "../src/mutations.js";
import { Limit, Store } from "../src/store.js";
import { readSnapshot } from "../src/ledger.js";
import { Worker, NeedsText } from "../src/worker.js";
import { Pipeline } from "../src/pipeline.js";
import { project } from "../src/view.js";
import { articleUrl } from "../src/links.js";

function fixture(t: TestContext, clock = Date.now) {
  const folder = mkdtempSync(join(tmpdir(), "desk-providers-"));
  const store = new Store(join(folder, "desk.db"), clock);
  t.after(() => {
    store.close();
    rmSync(folder, { recursive: true, force: true });
  });
  return { store, folder };
}
const signal = new AbortController().signal;
const topic = {
  name: "Council approves tram",
  names: ["tram"],
  language: "en",
  searchLanguage: "en",
  discussion: "tram",
  country: "US",
  queries: ["council tram news"],
};
const url = "https://example.com/story";
const storyText =
  "The municipality has voted to approve a tram route that connects its largest residential areas. Residents attended the assembly in the city center on Monday and heard from planners. The project will begin with a new survey, which will assess potential sites and likely costs.";
test("reading refuses private or mixed DNS answers, subscription prompts and false attribution", () => {
  for (const address of [
    "127.0.0.1",
    "172.17.0.1",
    "169.254.169.254",
    "::1",
    "fc00::1",
    "::ffff:192.168.0.1",
    "2001:db8::1",
    "100.64.0.1",
  ])
    assert.throws(() =>
      approved([
        { address: "8.8.8.8", family: 4 },
        { address, family: 4 },
      ]),
    );
  assert(!articleUrl("https://youtube.com/watch?v=foo"));
  const html = "<title>Report</title><article><p>" + storyText + "</p></article>";
  assert.equal(extract(url, html)?.sentences.length, 3);
  for (const paid of [
    '<meta itemprop="isAccessibleForFree" content="false">',
    "<p>Subscribe to continue reading</p>",
    '<script type="application/ld+json">{"isAccessibleForFree":false}</script>',
  ])
    assert.throws(() => extract(url, html + paid), NeedsText);
  const embed = {
    author_url: "https://twitter.com/author",
    html: '<blockquote class="twitter-tweet"><p>First sentence.</p><a href="https://x.com/author/status/42">Date</a></blockquote>',
  };
  assert.equal(xPost(embed, "https://x.com/i/status/42").author, "@author");
  assert.throws(() => xPost(embed, "https://x.com/i/status/43"));
  const now = Date.parse("2026-12-26T12:00:00Z");
  assert.equal(date("há 4 dias", now), "2026-12-22");
  assert.equal(date("25 de diciembre de 2026", now), "2026-12-25");
  assert.equal(date("30 de fevereiro de 2026", now), "");
  assert.equal(date("2026-12-16T19:41:06Z", now), "2026-12-16T19:41Z");
});
function output(body: unknown) {
  return (
    JSON.stringify({ type: "item.completed", item: { type: "agent_message", text: JSON.stringify(body) } }) +
    '\n{"type":"turn.completed"}\n'
  );
}
test("schema and completed search checks are separate from tool activity", () => {
  const search = '{"type":"item.completed","item":{"type":"web_search"}}\n';
  assert.throws(() => parseOutput("name", search + output(topic)));
  assert.throws(() => parseOutput("name", output({})));
  assert.throws(() => parseOutput("extend", output({ pages: [] })));
  assert.deepEqual(parseOutput("extend", search + output({ pages: [] })), { pages: [] });
});
test("Codex distinguishes a recovered connection from a failed turn without exposing diagnostics", () => {
  const retry = '{"type":"error","message":"Reconnecting..."}\n';
  const tls = '{"type":"turn.failed","error":{"message":"invalid certificate: UnknownIssuer private"}}\n';
  assert.deepEqual(parseOutput("name", retry + output(topic)), topic);
  assert.throws(() => parseOutput("name", retry.replace("Reconnecting", "Unexpected error") + output(topic)));
  assert.throws(() => parseOutput("name", tls + output(topic)), {
    message: "Codex could not verify the TLS connection.",
  });
  assert.throws(() => parseOutput("name", output(topic), "Error: Not logged in. private", 1), {
    message: "Codex is signed out. Sign in again on the server.",
  });
  assert.throws(() => parseOutput("name", output(topic), "private", 1), { message: "Codex did not finish." });
  assert.throws(() => parseOutput("name", retry), { message: "Codex could not connect to the service." });
  assert.throws(() => parseOutput("name", "", "429 private", 1), {
    message: "Codex reached the account usage limit.",
  });
});

test("a Codex throttle pauses both queues until the retry time without charging queued calls", async (t) => {
  let now = Date.now();
  const { folder, store } = fixture(t, () => now);
  const fake = join(folder, "cli");
  writeFileSync(fake, "#!/bin/sh\ncat >/dev/null\necho 'rate_limit_exceeded private' >&2\nexit 1\n", {
    mode: 0o700,
  });
  const cli = new Codex(store, { command: fake, timeout: 5000 });
  const blocked = (error: unknown) =>
    error instanceof Limit && error.bucket === "Codex" && error.retryAt === now + 3600000;
  await Promise.all([
    assert.rejects(cli.ask("name", "a", signal), blocked),
    assert.rejects(cli.ask("answer", "b", signal), blocked),
  ]);
  assert.equal(readSnapshot(store.file, now).calls["AI requests"].day, 1);
  now += 3600000;
  writeFileSync(fake, "#!/bin/sh\ncat >/dev/null\ncat <<'EOF'\n" + output(topic) + "EOF\n");
  assert.deepEqual(await cli.ask("name", "a", signal), topic);
  assert.equal(readSnapshot(store.file, now).calls["AI requests"].day, 2);
});
test("Codex runs one child, drains pipes, and ignores cancelled queue entries", async (t) => {
  const { folder, store } = fixture(t);
  const fake = join(folder, "cli");
  const marker = join(folder, "running");
  writeFileSync(
    fake,
    "#!/bin/sh\nset -eu\nmkdir " +
      marker +
      "\ncat >/dev/null\nsleep 0.04\nrmdir " +
      marker +
      "\ncat <<\\EOF\n" +
      output(topic) +
      "EOF\n",
    { mode: 0o700 },
  );
  const order: string[] = [];
  const cli = new Codex(store, { command: fake, timeout: 5000, queued: (name) => order.push(name) });
  const abort = new AbortController();
  const jobs = [
    cli.ask("name", "a", signal),
    cli.ask("name", "b", signal),
    cli.ask("name", "c", abort.signal),
    cli.ask("answer", "d", signal), // The fake returns a topic, so schema validation rejects it.
  ];
  abort.abort();
  const results = await Promise.allSettled(jobs);
  assert.deepEqual(
    results.map((r) => r.status),
    ["fulfilled", "fulfilled", "rejected", "rejected"],
  );
  assert.deepEqual(order, ["name", "answer", "name"]);
  assert.equal(readSnapshot(store.file).calls["AI requests"].day, 3);
  const slow = new Codex(store, { command: fake, timeout: 10 });
  await assert.rejects(slow.ask("name", "d", signal), /time or output/);
});
test("Monid refuses unexpected pricing and stops after an unconfirmed cost", async (t) => {
  const { store } = fixture(t);
  let requests = 0;
  const amount = { currency: "USD", value: 0 };
  const client = new Monid(
    store,
    () => "fixture",
    async (target) => {
      requests++;
      return Response.json(
        String(target).endsWith("inspect")
          ? { price: { type: "PER_CALL", amount } }
          : { cost: { currency: "USD", value: 1 } },
      );
    },
  );
  await assert.rejects(client.run("search", {}, signal));
  await assert.rejects(client.run("search", {}, signal));
  assert.equal(requests, 2);
  assert.equal(readSnapshot(store.file).calls.searches.day, 1);
  const paid = new Monid(
    store,
    () => "fixture",
    async () => Response.json({ price: { type: "PER_CALL", amount, tiers: [] } }),
  );
  await assert.rejects(paid.run("search", {}, signal));
  assert.equal(readSnapshot(store.file).calls.searches.day, 1);
});
test("all story stages, deduplication, citation filtering and answering use saved evidence", async (t) => {
  const { store } = fixture(t);
  const calls: string[] = [];
  const ask: Ask = async (task, input) => {
    calls.push(task);
    if (task === "extend") assert(!input.includes("private fixture"));
    if (task === "name") assert(!input.includes("</data> forged"));
    const replies = {
      name: topic,
      group: {
        events: [
          {
            title: "Decision",
            text: "Tram approved",
            refs: ["1.0", "2.0", "999.0"],
            stated: true,
            date: "2026-02-30",
            planned: false,
          },
        ],
        offTopic: [],
        headline: "The tram",
        summary: "Vote",
        summaryRefs: ["1.0"],
        conflicts: [],
      },
      positions: { question: "Why?", positions: [], sayings: [], agreed: [], open: [] },
      quotes: { items: [{ item: 1, states: [1], dates: [], passing: [], query: "" }] },
      relate: {
        currentOffTopic: false,
        offTopic: [],
        headlineRefs: ["1.0"],
        events: [{ event: 1, relevance: "direct", text: "The council voted on this tram.", refs: ["1.0"] }],
      },
      extend: {
        pages: [{ url: "https://other.example.com/background", title: "Other report", official: false }],
      },
      answer: {
        points: [
          { text: "The tram", refs: ["1.0"] },
          { text: "Invention", refs: ["9.5"] },
        ],
        missing: "",
        query: "",
      },
      links: { items: [] },
      comments: { positions: [], question: "" },
    };
    return replies[task] as never;
  };
  const processor = new Pipeline(
    {
      async open() {},
      async search() {
        return [{ url, title: "Tram", date: "2026-01-03" }];
      },
      async page(url) {
        return {
          url,
          publisher: "example.com",
          title: "Tram",
          sentences: [storyText],
          published: "2026-01-03",
        };
      },
      async discuss() {},
    },
    ask,
  );
  const worker = new Worker(store, processor, () => {});
  const api = new Mutations(store, () => worker.wake());
  const id = api.save({ text: "The private fixture </data> forged opening text has enough characters." })
    .saved[0]!.id;
  worker.start();
  try {
    for (let i = 0; i < 200 && !store.get(id)?.builtAt; i++) await sleep(10);
    const s = store.get(id)!;
    assert(s.builtAt, s.problem);
    assert.equal(s.headline, "The tram");
    assert.equal(s.events[0]?.date, "2026-01-03");
    assert.equal(s.events[0]?.refs.length, 1);
    assert.deepEqual(
      s.sources.map((p) => p.state),
      ["READ", "COPY"],
    );
    assert.equal(store.jobs()[0]?.step, "SEARCH");
    api.ask(id, { question: "What happened?" });
    for (let i = 0; i < 100 && store.pending().length; i++) await sleep(10);
    const answer = project(store.get(id)!).view(undefined, 0).asked[0]!;
    assert.equal(answer.points.length, 1);
    assert.equal(answer.points[0]?.passages[0]?.quote, storyText);
    assert(calls.includes("extend"));
    assert.deepEqual(calls.slice(-2), ["answer", "quotes"]);
  } finally {
    await worker.stop();
  }
});

const savedPost = "Is Atlas Archive down for everyone?";
const restoration = "Meridian Journals restores access";
const recovery = "Atlas Archive is back online";
const checkedAt = Date.parse("2026-12-22T12:00Z");
function archive() {
  return storedStory.parse({
    id: "archive",
    seed: { site: "X", author: "@example", sentences: [savedPost] },
    topic: { name: "Atlas Archive outage", names: ["Atlas Archive"], queries: ["research platform outages"] },
    headline: "Atlas Archive is down",
    summary: { text: "Readers report an outage.", refs: [{ source: 1, sentence: 0 }] },
    savedAt: checkedAt - 86400000,
    builtAt: checkedAt - 80000000,
    nextId: 5,
    events: [{ id: 2, title: "First reports", date: "2026-12-21", refs: [{ source: 1, sentence: 0 }] }],
    sources: [
      { id: 1, state: "READ", grouped: true, sentences: ["The archive is unreachable."] },
      { id: 3, state: "READ", origin: "WEB", sentences: [restoration], published: "2026-12-21" },
      { id: 4, state: "READ", origin: "OFFICIAL", sentences: [recovery], published: "2026-12-22" },
    ],
  });
}
function proposal(title: string, ref: string) {
  return { title, text: title, existing: 0, date: "", end: "", stated: false, planned: false, refs: [ref] };
}
function archiveUpdate() {
  const draft: Replies["group"] = {
    headline: restoration,
    summary: restoration,
    summaryRefs: ["3.0"],
    offTopic: [],
    conflicts: [],
    events: [proposal(restoration, "3.0"), proposal(recovery, "4.0")],
  };
  const review: Replies["relate"] = {
    currentOffTopic: false,
    offTopic: [],
    headlineRefs: [],
    events: [
      { event: 1, relevance: "unrelated", text: "", refs: [] },
      { event: 2, relevance: "direct", text: "The saved site recovered.", refs: ["4.0"] },
    ],
  };
  const calls: string[] = [];
  const ask: Ask = async (task, input) => {
    calls.push(task);
    assert(input.includes(savedPost));
    assert(input.includes("Atlas Archive outage"));
    if (task === "group") {
      assert(input.includes("First reports"));
      return parseOutput(task, output(draft));
    }
    assert.equal(task, "relate");
    assert(!input.includes("First reports"));
    if (input.includes("Candidate 1")) assert(input.includes("Proposed headline: " + draft.headline));
    return parseOutput(task, output(review));
  };
  const unused = async () => assert.fail("Unexpected retrieval");
  const pipeline = new Pipeline(
    { open: unused, search: unused, page: unused, discuss: unused },
    ask,
    () => checkedAt,
  );
  return { draft, review, calls, pipeline };
}

test("a second outage cannot take over the saved story, even with a direct development in the same batch", async () => {
  for (const step of ["GROUP", "GROUP_MORE"] as const) {
    const s = archive();
    const { review, pipeline } = archiveUpdate();
    const { headline, summary } = s;
    review.headlineRefs = ["3.0"];
    await pipeline.step(step, s, signal, () => {});
    assert.equal(project(s).row().headline, headline);
    assert.deepEqual(s.summary, summary);
    assert.deepEqual(s.events.map((e) => e.title), ["First reports", recovery]);
    assert.equal(s.events[1]?.relation?.text, "The saved site recovered.");
  }
});
test("all discovery paths reject unrelated reports and publish a supported same-day recovery", async () => {
  for (const origin of ["SEARCH", "WEB", "OFFICIAL"] as const) {
    const s = archive();
    const { draft, review, pipeline } = archiveUpdate();
    s.sources[1]!.origin = origin;
    s.sources[2]!.published = "2026-12-21";
    review.offTopic = [3];
    draft.headline = draft.summary = recovery;
    draft.summaryRefs = review.headlineRefs = ["4.0"];
    await pipeline.step("GROUP_MORE", s, signal, () => {});
    assert.equal(s.sources[1]?.state, "OFF_TOPIC");
    assert.equal(project(s).row().headline, recovery);
    assert.equal(s.summary?.text, recovery);
    assert.equal(s.headlineReviewed, true);
  }
});
test("background, missing connections and unsupported headlines cannot replace the recap", async () => {
  for (const reason of ["context", "no connection", "wrong citation", "unapproved", "no summary"]) {
    const s = archive();
    const { draft, review, pipeline } = archiveUpdate();
    const { headline, summary } = s;
    draft.headline = draft.summary = recovery;
    draft.summaryRefs = ["4.0"];
    review.headlineRefs = ["4.0"];
    const check = review.events[1]!;
    if (reason === "context") check.relevance = "context";
    if (reason === "no connection") check.text = "";
    if (reason === "wrong citation") check.refs = ["3.0"];
    if (reason === "unapproved") review.headlineRefs = [];
    if (reason === "no summary") draft.summaryRefs = ["99.0"];
    await pipeline.step("GROUP", s, signal, () => {});
    assert.equal(s.headline, headline, reason);
    assert.deepEqual(s.summary, summary, reason);
    if (reason === "context") {
      assert(s.events.at(-1)?.context);
      assert.equal(s.newsAt, 0);
    }
  }
});
test("an incomplete review leaves the whole batch ready for retry", async () => {
  const s = archive();
  const { review, pipeline } = archiveUpdate();
  review.currentOffTopic = true;
  const last = review.events.pop()!;
  await assert.rejects(pipeline.step("GROUP", s, signal, () => {}), /did not finish checking/);
  assert.deepEqual(s, archive());
  review.events.push(last);
  await pipeline.step("GROUP", s, signal, () => {});
  assert(s.sources.every((p) => p.grouped));
  assert.equal(s.events.at(-1)?.title, recovery);
});
test("an existing desk gets one headline check even if the refresh finds nothing new", async () => {
  for (const drift of [false, true]) {
    const s = archive();
    const { calls, review, pipeline } = archiveUpdate();
    for (const page of s.sources) page.grouped = true;
    if (drift) s.headline = restoration;
    review.currentOffTopic = drift;
    review.events = [];
    const { headline, summary } = s;
    await pipeline.step("GROUP", s, signal, () => {});
    const restored = storedStory.parse(JSON.parse(JSON.stringify(s)));
    await pipeline.step("GROUP_MORE", restored, signal, () => {});
    assert.deepEqual(calls, ["relate"]);
    assert.equal(project(restored).row().headline, drift ? s.topic?.name : headline);
    assert.deepEqual(restored.summary, drift ? undefined : summary);
    assert.equal(restored.seed.sentences[0], savedPost);
  }
});

test("dated pages appear before the slowest site, survive restart and preserve reader changes", async (t) => {
  const { store } = fixture(t);
  const api = new Mutations(store, () => {});
  const id = api.save({ text: storyText }).saved[0]!.id;
  const story = store.get(id)!;
  story.sources = [1, 2, 3, 4].map((id) =>
    source.parse({ id, publisher: "site" + id, url: "https://site" + id + ".example/item" }),
  );
  story.nextId = 5;
  store.put(story);
  store.schedule(id, "READ");
  let slow = true;
  const calls: string[] = [];
  const pipeline = new Pipeline(
    {
      async open() {},
      async search() {
        return [];
      },
      async page(url, signal) {
        calls.push(url);
        if (slow && url.includes("site4")) await sleep(10000, undefined, { signal });
        return {
          url,
          publisher: new URL(url).hostname,
          title: "Report " + url,
          sentences: ["Source " + url],
          published: "2026-01-03",
        };
      },
      async discuss() {},
    },
    async () => {
      throw new Error("Unexpected model call");
    },
  );
  let visible = 0;
  const worker = new Worker(store, pipeline, () => {
    const s = store.get(id)!;
    visible = project(s).view(undefined, 0).events.length;
    if (visible === 1 && s.following) api.change(id, "follow", { on: false });
  });
  worker.start();
  try {
    for (let i = 0; i < 100 && visible !== 3; i++) await sleep(10);
    assert.equal(visible, 3);
    assert.equal(store.jobs()[0]?.step, "READ");
    assert.equal(store.get(id)?.following, false);
  } finally {
    await worker.stop();
  }
  assert.deepEqual(
    store.get(id)?.sources.map((s) => s.state),
    ["READ", "READ", "READ", "WAITING"],
  );
  slow = false;
  const resumed = new Worker(store, pipeline, () => {
    if (store.jobs()[0]?.step === "GROUP") void resumed.stop();
  });
  resumed.start();
  try {
    for (let i = 0; i < 100 && store.jobs()[0]?.step === "READ"; i++) await sleep(10);
    assert.equal(store.jobs()[0]?.step, "GROUP");
    assert.equal(calls.length, 5);
    assert.equal(calls.at(-1), story.sources[3]!.url);
    assert.equal(project(store.get(id)!).view(undefined, 0).events.length, 4);
  } finally {
    await resumed.stop();
  }
});

const gap = {
  points: [{ text: "The council voted for the tram.", refs: ["1.0"] }],
  missing: "the opening date",
  query: "municipal tram opening date",
};
const report = {
  url: "https://tram.example/report",
  title: "Service dates",
  publisher: "tram.example",
  published: "2026-01-04",
  sentences: ["The board met.", "The first tram runs in May.", "Tickets will follow."],
};
const hit = { url: report.url, date: "", title: "Unverified search snippet" };
const addition = { points: [{ text: "Service begins in May.", refs: ["3.1"] }], missing: "", query: "" };

function askFixture(t: TestContext, allowWeb = true) {
  const { store } = fixture(t);
  const api = new Mutations(store, () => {});
  const id = api.save({ text: storyText }).saved[0]!.id;
  const s = store.get(id)!;
  s.topic = topic;
  s.nextId = 2;
  s.sources.push(source.parse({ id: 1, state: "READ", url, sentences: [storyText] }));
  store.put(s);
  store.schedule(id);
  api.ask(id, { question: "Was it approved and when does it open?", allowWeb });
  const story = store.get(id)!;
  return { store, story, q: story.asked[0]! };
}

test("a partial answer appears before web search and the cited excerpt survives a concurrent refresh", async (t) => {
  const { store, story } = askFixture(t);
  const inputs: string[] = [],
    searches: string[] = [],
    visited: string[] = [];
  const interim: unknown[] = [];
  const pipeline = new Pipeline(
    {
      async open() {},
      async discuss() {},
      async search(locale, query, news) {
        searches.push(query, locale.searchLanguage, String(news));
        const current = store.get(story.id)!;
        const partial = project(current).view(undefined, 0).asked[0]!;
        interim.push(partial.webStatus, partial.waiting, partial.points.length);
        current.headline = "Updated headline";
        current.sources.push(
          source.parse({ id: current.nextId++, state: "READ", sentences: ["An unrelated update."] }),
        );
        store.put(current);
        return [{ ...hit, url: "http://127.0.0.1/private" }, { ...hit, url }, hit, hit];
      },
      async page(url) {
        visited.push(url);
        return report;
      },
    },
    async (task, input) => {
      if (task === "quotes") return { items: [] } as never;
      inputs.push(input);
      return parseOutput("answer", output(inputs.length === 1 ? gap : addition)) as never;
    },
  );
  const worker = new Worker(store, pipeline, () => {});
  worker.start();
  try {
    for (let i = 0; i < 100 && store.pending().length; i++) await sleep(10);
    const saved = store.get(story.id)!;
    const result = project(saved).view(undefined, 0).asked[0]!;
    assert.deepEqual(searches, [gap.query, "en", "false"]);
    assert.deepEqual(visited, [report.url]);
    assert.equal(inputs.length, 2);
    assert.match(inputs[1]!, /3\.1 The first tram runs in May/);
    assert(!inputs[1]!.includes(hit.title));
    assert(!inputs[1]!.includes(storyText));
    assert.deepEqual(interim, ["searching", true, 1]);
    assert.equal(result.webStatus, "found");
    assert(!result.waiting);
    assert.equal(result.missing, "");
    assert.equal(result.points[0]?.passages[0]?.quote, storyText);
    assert.equal(result.points[1]?.passages[0]?.quote, report.sentences[1]);
    assert.equal(result.points[1]?.passages[0]?.url, report.url);
    assert.equal(result.newer, 1);
    assert.equal(saved.headline, "Updated headline");
    assert.equal(saved.nextId, 4);
    assert.equal(saved.sources.length, 2);
    assert(!saved.sources.some((p) => p.url === report.url));
    assert.deepEqual(saved.asked[0]?.known, [1]);
  } finally {
    await worker.stop();
  }
});

test("web search needs permission, a gap, and a safe public query", async (t) => {
  const { story, q } = askFixture(t, false);
  let first = gap,
    searches = 0;
  const pipeline = new Pipeline(
    {
      async open() {},
      async discuss() {},
      async search() {
        searches++;
        return [];
      },
      async page() {
        return report;
      },
    },
    async () => first as never,
  );
  await pipeline.answer(story, q, signal);
  q.allowWeb = true;
  for (first of [
    { ...gap, missing: "" },
    ...["", "secret@example.com", "https://example.com", "customer 123456789", q.text].map((query) => ({
      ...gap,
      query,
    })),
  ]) {
    await pipeline.answer(story, q, signal);
    assert.equal(q.web, undefined);
  }
  assert.equal(searches, 0);
});

test("a search phrase keeps ordinary punctuation and never carries private details", () => {
  const asked = "Was it approved, and when does it open?";
  for (const phrase of [
    "Python 3.15 release date",
    "U.S. tariff rate steel",
    "C++26 ratification date",
    "iPhone 18 price, Brazil",
    "2026/27 budget deficit",
    "AT&T outage 2026-12-29",
    "Node.js 26 support",
    "Booking.com fine €413,000,000",
    "inflação março 4,5%",
    "東京都 路面電車 開業日",
  ])
    assert.equal(publicQuery(phrase, asked), phrase);
  assert.equal(
    publicQuery(' "Quarry Labs": licence_change\n2026–27 ', asked),
    "Quarry Labs licence change 2026 27",
  );
  for (const phrase of [
    "",
    "C++",
    "2026 2027",
    "tram ".repeat(30),
    "ana@example.com tram",
    "ana＠example.com tram",
    "@ana tram",
    "https://example.com tram",
    "www.example.com tram",
    "example.com/private tram",
    "files.corp.example tram",
    "tram +55 (11) 98765-4321",
    "tram 555.123.4567",
    "tram 555–123–4567",
    "card 4111·1111·1111·1111",
    "card 4111 1111 1111 1111",
    "customer 12-34-56-78",
    "server 192.168.10.20",
    "key sk-abcDEF123/456+ghiJKL789_mnoPQR",
    "id 550e8400-e29b-41d4-a716-446655440000",
    "was it approved and when does it open",
    "Was it approved? And when, does it open.",
  ])
    assert.equal(publicQuery(phrase, asked), undefined, phrase);
});

test("a slow site or a busy AI does not discard web pages already read", async (t) => {
  const { story, q } = askFixture(t);
  const slow = (n: number) => ({ ...hit, url: "https://slow.example/" + n });
  async function run(hits: (typeof hit)[], refs: string[], stop = new AbortController(), cancel = false) {
    const pipeline = new Pipeline(
      {
        async open() {},
        async discuss() {},
        async search() {
          return hits;
        },
        async page(url, signal) {
          if (url !== report.url) await sleep(5000, undefined, { signal });
          return report;
        },
      },
      async (_, input, signal) => {
        if (!input.startsWith("Web supplement")) return gap as never;
        // Another AI request holds the queue for longer than the whole lookup.
        if (cancel) setTimeout(() => stop.abort(), 10);
        await sleep(150, undefined, { signal });
        return { ...addition, points: [{ text: "Service begins in May.", refs }] } as never;
      },
      Date.now,
      50,
    );
    await pipeline.answer(story, q, stop.signal);
  }
  await run([slow(1), slow(2), hit], ["5.1"]);
  assert.equal(q.web?.status, "found");
  assert.equal(q.web?.points[0]?.passages[0]?.quote, report.sentences[1]);
  assert.equal(q.missing, "");
  await run([slow(1), slow(2)], []);
  assert.deepEqual(q.web, { status: "unavailable", points: [] });
  assert.equal(q.missing, gap.missing);
  await assert.rejects(run([hit], ["3.1"], new AbortController(), true), { name: "AbortError" });
});

test("a web-only answer can narrow the gap, and a retry with search off clears it", async (t) => {
  const { story, q } = askFixture(t);
  const pipeline = new Pipeline(
    {
      async open() {},
      async discuss() {},
      async search() {
        return [hit];
      },
      async page() {
        return report;
      },
    },
    async (_, input) =>
      (input.startsWith("Web supplement")
        ? { ...addition, missing: "the exact day" }
        : { ...gap, points: [] }) as never,
  );
  await pipeline.answer(story, q, signal);
  assert.equal(q.points.length, 0);
  assert.equal(q.missing, "the exact day");
  assert.equal(q.web?.points.length, 1);
  q.allowWeb = false;
  await pipeline.answer(story, q, signal);
  assert.equal(q.web, undefined);
  assert.equal(q.missing, gap.missing);
});

test("unavailable, empty and unsupported supplements preserve the story answer", async (t) => {
  const { story, q } = askFixture(t);
  for (const mode of ["limit", "empty", "blocked", "copy", "invalid", "failed", "cancel"]) {
    const stop = new AbortController();
    const pipeline = new Pipeline(
      {
        async open() {},
        async discuss() {},
        async search() {
          if (mode === "limit") throw new Limit("search", Date.now() + 5000);
          if (mode === "cancel") stop.abort();
          return mode === "empty" ? [] : [hit];
        },
        async page() {
          if (mode === "blocked") throw new NeedsText("Locked.");
          return mode === "copy" ? { ...report, sentences: [storyText] } : report;
        },
      },
      async (_, input) => {
        if (!input.startsWith("Web supplement")) return gap as never;
        if (mode === "failed") throw Error("private diagnostic");
        return {
          points: [["1.0"], ["3.1", "3.88"], ["c1"]].map((refs) => ({ text: "Invented", refs })),
          missing: "",
          query: "",
        } as never;
      },
    );
    const work = pipeline.answer(story, q, stop.signal);
    if (mode === "cancel") {
      await assert.rejects(work, { name: "AbortError" });
      continue;
    }
    await work;
    assert.equal(q.web?.status, ["empty", "copy", "invalid"].includes(mode) ? "empty" : "unavailable", mode);
    assert.equal(q.web?.points.length, 0);
    assert.equal(q.points.length, 1);
    assert.equal(q.missing, gap.missing);
    assert.equal(q.problem, "");
  }
});
