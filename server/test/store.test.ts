import { test, type TestContext } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync, rmSync } from "node:fs";
import { randomUUID } from "node:crypto";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { once } from "node:events";
import { setTimeout as sleep } from "node:timers/promises";
import { Store, day, Limit } from "../src/store.js";
import { Mutations } from "../src/mutations.js";
import { Worker } from "../src/worker.js";
import { source } from "../src/model.js";
import { link } from "../src/links.js";
import { listen } from "../src/server.js";
import { readSnapshot } from "../src/ledger.js";

function fixture(t: TestContext) {
  const dir = mkdtempSync(join(tmpdir(), "parallax-store-"));
  const file = join(dir, "desk.db");
  let at = 1800000000000;
  const clock = () => at;
  const store = new Store(file, clock);
  t.after(() => {
    if (store.db.isOpen) store.close();
    rmSync(dir, { recursive: true, force: true });
  });
  const changes: string[] = [];
  const api = new Mutations(store, (id) => changes.push(id));
  return { api, store, file, changes, clock, advance: (ms: number) => (at += ms) };
}
const text = "A sufficiently long piece of invented text to store as an article.";
test("link keys match the existing desk and refuse local networks", () => {
  assert.equal(
    link("https://old.reddit.com/r/world/comments/AbCd1/title").key,
    link("https://redd.it/abcd1").key,
  );
  assert.equal(
    link("https://twitter.com/person/status/123/photo/1").key,
    link("https://x.com/i/web/status/123").key,
  );
  assert.equal(link("http://example.com/a?utm_source=b#c").key, "https://example.com/a");
  for (const url of [
    "https://127.0.0.1/",
    "http://10.0.0.1/",
    "https://[::1]/",
    "https://localhost/",
    "https://x.com/a",
  ])
    assert.throws(() => link(url));
});
test("single writer, atomic batches, retries across restart, conflict and expiry", (t) => {
  const { api, store, file, clock, advance } = fixture(t);
  assert.throws(() => new Store(file));
  const old = api.save({ text: "https://example.org/a" }).saved[0]!;
  const batch = { requestId: randomUUID(), text: "https://example.org/a https://example.com/b" };
  store.db.exec(
    "CREATE TRIGGER fail BEFORE INSERT ON request BEGIN SELECT raise(ABORT,'fixture failure'); END",
  );
  assert.throws(() => api.save(batch));
  assert.equal(store.jobs().length, 1);
  store.db.exec("DROP TRIGGER fail");
  const result = api.save(batch);
  assert.deepEqual(result.saved[0], { ...old, new: false });
  assert(result.saved[1]!.new);
  const id = result.saved[1]!.id;
  api.change(id, "delete", {});
  store.close();
  const next = new Store(file, clock);
  try {
    const restarted = new Mutations(next, () => {
      throw Error("duplicate notification");
    });
    assert.deepEqual(restarted.save(batch), result);
    assert(!next.get(id));
    assert.throws(() => restarted.save({ ...batch, text }), { status: 409 });
    advance(7 * day);
    const writes = new Mutations(next, () => {});
    assert.notEqual(writes.save({ ...batch, text }).saved[0]!.id, id);
  } finally {
    next.close();
  }
});
test("questions replay after forgetting, and seen advances only once", (t) => {
  const { store, api, changes, clock } = fixture(t);
  const id = api.save({ text }).saved[0]!.id;
  const s = store.get(id)!;
  s.sources.push(source.parse({ id: 1, state: "READ", sentences: ["A fact."] }));
  s.nextId = 2;
  s.unknown = "retained";
  store.put(s);
  const ask = { requestId: randomUUID(), question: "What happened?" };
  const answer = api.ask(id, ask);
  assert.deepEqual(api.ask(id, ask), answer);
  assert.throws(() => api.ask(id, { ...ask, allowWeb: true }), { status: 409 });
  assert.throws(() => api.ask(id, { ...ask, allowWeb: "false" }), { status: 400 });
  assert.equal(store.get(id)?.asked[0]?.allowWeb, false);
  assert.equal(store.pending().length, 1);
  api.change(id, "forget", { question: answer.questionId });
  assert.deepEqual(api.ask(id, ask), answer);
  assert.equal(store.pending().length, 0);
  changes.length = 0;
  for (const at of [clock() + 10, clock(), clock() - 5]) api.change(id, "seen", { at });
  assert.deepEqual(changes, [id]);
  assert.equal(store.get(id)?.seenAt, clock());
  assert.equal(store.get(id)?.unknown, "retained");
});
test("AI attempts are counted without a cap while searches and social retain their limits", (t) => {
  const { store, api, advance, file, clock } = fixture(t);
  api.settings({ searches: "2", aiRequests: 0 });
  assert.deepEqual(readSnapshot(file, clock()).limits, { searches: 2 });
  for (let i = 0; i < 205; i++) store.take("AI requests");
  assert.equal(readSnapshot(file, clock()).calls["AI requests"].day, 205);
  api.settings({ searches: 2 });
  store.take("searches");
  assert.throws(() => store.take("searches", 2), Limit);
  assert.equal(readSnapshot(file, clock()).calls.searches.day, 1);
  advance(day);
  store.take("searches", 2);
  for (let i = 0; i < 45; i++) store.take("social");
  assert.throws(() => store.take("social"), Limit);
  advance(3600000);
  store.take("social");
});
test("interrupted job resumes and respects changes committed during the step", async (t) => {
  const { store, api } = fixture(t);
  const id = api.save({ text }).saved[0]!.id;
  let started!: () => void;
  const entered = new Promise<void>((resolve) => (started = resolve));
  const paused = new Worker(
    store,
    {
      async step(_, s, signal) {
        s.headline = "uncommitted";
        started();
        await once(signal, "abort");
        return "NAME";
      },
      async answer() {},
    },
    () => {},
  );
  paused.start();
  await entered;
  await paused.stop();
  assert.equal(store.get(id)?.headline, "");
  assert.equal(store.jobs()[0]?.step, "OPEN");
  const resumed = new Worker(
    store,
    {
      async step(_, s) {
        api.change(id, "follow", { on: false });
        s.headline = "resumed";
        return "DONE";
      },
      async answer() {},
    },
    () => {},
  );
  resumed.start();
  try {
    for (let i = 0; i < 100 && store.jobs().length; i++) await sleep(10);
    assert.equal(store.get(id)?.headline, "resumed");
    assert.equal(store.get(id)?.following, false);
    assert.equal(store.jobs().length, 0);
  } finally {
    await resumed.stop();
  }
});
test("HTTP validates writes and concurrent versioned retries create a single story", async (t) => {
  const { api, file, store } = fixture(t);
  const server = listen(file, 0, { actions: api });
  await once(server, "listening");
  t.after(() => server.close());
  const address = server.address();
  assert(address && typeof address === "object");
  const origin = "http://127.0.0.1:" + address.port;
  const post = (payload: string) =>
    fetch(origin + "/api/v1/save", {
      method: "POST",
      headers: { Origin: origin, "Content-Type": "application/json" },
      body: payload,
    });
  const payload = JSON.stringify({ text, requestId: randomUUID() });
  const replies = await Promise.all([post(payload), post(payload)]);
  assert.deepEqual(await replies[0]!.json(), await replies[1]!.json());
  assert.equal(store.jobs().length, 1);
  assert.equal((await post("bad")).status, 400);
  assert.equal((await post("x".repeat(200001))).status, 413);
});
test("answers survive a failed quote check and forgetting cancels only that question", async (t) => {
  const { store, api } = fixture(t);
  const id = api.save({ text }).saved[0]!.id;
  const s = store.get(id)!;
  s.sources.push(source.parse({ id: 1, state: "READ", sentences: ["An actual quotation."] }));
  s.nextId = 2;
  store.put(s);
  const first = api.ask(id, { question: "What was said?" });
  const second = api.ask(id, { question: "Why?" });
  const checked: number[] = [];
  let running: AbortSignal | undefined;
  let cancelled: AbortSignal | undefined;
  const worker = new Worker(
    store,
    {
      async step(_, _s, signal) {
        running = signal;
        await once(signal, "abort");
        return "NAME";
      },
      async answer(_, q) {
        q.points = [
          { text: "A statement", refs: [{ source: 1, sentence: 0 }], comments: [], passing: [], dated: [] },
        ];
      },
      async checkAnswer(_, q, signal) {
        checked.push(q.id);
        if (q.id === first.questionId) {
          cancelled = signal;
          await once(signal, "abort");
        } else throw new Error("No capacity");
      },
    },
    () => {},
  );
  const client = new Mutations(store, (id, cancel) => {
    if (cancel !== undefined) worker.cancel(id, cancel === "story" ? undefined : cancel);
    worker.wake();
  });
  worker.start();
  try {
    for (let i = 0; i < 100 && checked.length < 2; i++) await sleep(10);
    assert.equal(checked.length, 2);
    assert(store.get(id)!.asked.every((q) => q.answeredAt && q.points.length && !q.problem));
    client.change(id, "forget", { question: first.questionId });
    assert.equal(cancelled?.aborted, true);
    assert.equal(running?.aborted, false);
    assert.deepEqual(
      store.get(id)!.asked.map((q) => q.id),
      [second.questionId],
    );
  } finally {
    await worker.stop();
  }
});
