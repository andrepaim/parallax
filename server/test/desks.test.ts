import { spawnSync } from "node:child_process";
import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { mkdtempSync, rmSync, mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { DatabaseSync } from "node:sqlite";
import { Limit, Store } from "../src/store.js";
import { Mutations } from "../src/mutations.js";
import { backup, restore } from "../src/backup.js";
import { readSnapshot } from "../src/ledger.js";
import { Codex, CodexQueue } from "../src/codex.js";
import { Monid, MonidAccount } from "../src/monid.js";
import { once } from "node:events";
import { request, type IncomingMessage } from "node:http";
import { Google, cookieName } from "../src/auth.js";
import { serve } from "../src/service.js";
import { Worker, type Processor } from "../src/worker.js";

const owner = "owner@gmail.com",
  reader = "reader@gmail.com";
function home(t: TestContext) {
  const dir = mkdtempSync(join(tmpdir(), "private-desks-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  return dir;
}

function legacy(file: string) {
  const db = new DatabaseSync(file);
  db.exec(`
    CREATE TABLE story(id TEXT PRIMARY KEY,link TEXT UNIQUE,saved_at INTEGER NOT NULL,deleted_at INTEGER,body TEXT NOT NULL);
    CREATE TABLE job(story TEXT PRIMARY KEY REFERENCES story(id) ON DELETE CASCADE,step TEXT NOT NULL,run_at INTEGER NOT NULL,attempts INTEGER NOT NULL);
    CREATE TABLE setting(name TEXT PRIMARY KEY,body TEXT NOT NULL);
    CREATE TABLE call(bucket TEXT NOT NULL,at INTEGER NOT NULL);
    CREATE TABLE request(id TEXT PRIMARY KEY,fingerprint TEXT NOT NULL,result TEXT NOT NULL,at INTEGER NOT NULL);
    INSERT INTO story VALUES('older','key',10,NULL,'{"id":"older","savedAt":10}'),('hidden',NULL,11,12,'{"id":"hidden","savedAt":11}');
    INSERT INTO job VALUES('older','OPEN',15,2);
    INSERT INTO setting VALUES('limits','{"searches":13}');
    INSERT INTO call VALUES('searches',13);
    INSERT INTO request VALUES('retry','fp','{}',14);
  `);
  return db;
}

test("migrate legacy records once, preserve private accounts through recovery, refuse a different owner or local listener", (t) => {
  const dir = home(t),
    file = join(dir, "desk.db"),
    snapshot = join(dir, "snapshot.db"),
    recovered = join(dir, "scratch", "desk.db");
  legacy(file).close();
  backup(file, join(dir, "before.db"));
  const store = new Store(file, () => 20, owner);
  try {
    assert.equal(store.get("older")?.savedAt, 10);
    assert.equal(store.get("hidden"), undefined);
    assert.equal(store.jobs()[0]?.attempts, 2);
    assert.equal(readSnapshot(file, 20, "primary").limits.searches, 13);
    assert.equal(readSnapshot(file, 20, "primary").calls.searches.day, 1);
    assert.equal(store.db.prepare("SELECT user_id FROM request WHERE id='retry'").get()?.user_id, "primary");
    assert.throws(() => store.db.prepare("SELECT * FROM story"));
    store.manage("add", reader);
    assert.throws(() => store.manage("add", reader.toUpperCase()));
    assert.throws(() => store.manage("disable", owner));
    const id = store.identify(reader, "reader-sub")!;
    assert(id);
    assert.equal(store.identify(reader, "other-sub"), undefined);
    assert.throws(() => store.identify(owner, "reader-sub"));
    const other = store.forUser(id);
    assert.equal(other.get("older"), undefined);
    assert.throws(() => other.schedule("older"));
    other.deleted("hidden", null);
    assert.equal(store.get("hidden"), undefined);
    assert.equal(other.jobs().length, 0);
    assert.equal(readSnapshot(file, 20, id).calls.searches.day, 0);
    const save = { requestId: "d1431e04-d7c0-48f6-a999-816cbc6be85a", text: "https://example.org/same" };
    const a = new Mutations(store, () => {}),
      b = new Mutations(other, () => {});
    const mine = a.save(save).saved[0]!.id,
      theirs = b.save(save).saved[0]!.id;
    assert.notEqual(mine, theirs);
    a.change(mine, "delete", {});
    assert(b.save(save).saved[0]!.id === theirs);
    assert(other.get(theirs));
    store.manage("disable", reader);
    assert.equal(store.identify(reader, "reader-sub"), undefined);
    assert.throws(() => store.forUser(id));
    backup(file, snapshot);
  } finally {
    store.close();
  }
  restore(snapshot, recovered);
  assert.throws(() => new Store(recovered));
  assert.throws(() => new Store(recovered, Date.now, reader));
  const opened = new Store(recovered, () => 21, owner);
  try {
    assert.equal(opened.users().length, 2);
    assert.equal(opened.identify(reader, "reader-sub"), undefined);
    opened.manage("enable", reader);
    const id = opened.identify(reader, "reader-sub")!;
    assert.equal(opened.forUser(id).jobs().length, 1);
    assert.equal(opened.jobs()[0]?.id, "older");
  } finally {
    opened.close();
  }
});

test("a failed migration rolls all tables and version back", (t) => {
  const file = join(home(t), "desk.db");
  const db = legacy(file);
  db.exec("CREATE TABLE owned_story(bad TEXT)");
  db.close();
  assert.throws(() => new Store(file, Date.now, owner));
  const check = new DatabaseSync(file);
  try {
    assert.equal(check.prepare("PRAGMA user_version").get()?.user_version, 0);
    assert.equal(check.prepare("SELECT COUNT(*) AS n FROM story").get()?.n, 2);
    assert.throws(() => check.prepare("SELECT * FROM user"));
  } finally {
    check.close();
  }
});

test("two authenticated readers cannot see or modify each other's data, events or devices", async (t) => {
  const dir = home(t),
    file = join(dir, "desk.db"),
    origin = "https://desk.example";
  const initial = new Store(file, Date.now, owner);
  initial.manage("add", reader);
  initial.close();
  let email = "",
    nonce = "";
  const google = new Google(origin, owner, "fixture", async () => ({
    email,
    nonce,
    email_verified: true,
    sub: email,
  }));
  const service = serve(
    file,
    dir,
    0,
    {
      async step() {
        return "DONE";
      },
      async answer() {},
    },
    undefined,
    { google, bind: "127.0.0.1" },
  );
  t.after(() => service.close());
  await once(service.server, "listening");
  const addr = service.server.address();
  assert(addr && typeof addr === "object");
  const port = addr.port;
  async function login(address: string) {
    email = address;
    const attempt = google.begin();
    nonce = new URL(attempt.location).searchParams.get("nonce")!;
    return google.finish(attempt.state, attempt.state, "auth");
  }
  function send(token: string, path: string, body?: unknown, session = google.session(token)?.id) {
    return new Promise<IncomingMessage>((resolve, reject) => {
      const req = request(
        {
          hostname: "127.0.0.1",
          port,
          path: "/api/v1/" + path,
          method: body === undefined ? "GET" : "POST",
          headers: {
            host: "desk.example",
            origin,
            "content-type": "application/json",
            cookie: cookieName + "=" + token,
            "x-parallax-session": session ?? "",
            "X-Forwarded-Email": owner,
          },
        },
        resolve,
      );
      req.on("error", reject);
      req.end(JSON.stringify(body));
    });
  }
  async function api(token: string, path: string, body?: unknown, status = 200, session?: string) {
    const res = await send(token, path, body, session);
    let text = "";
    for await (const chunk of res) text += chunk;
    assert.equal(res.statusCode, status, path);
    return JSON.parse(text);
  }
  assert.equal(await login("unknown@gmail.com"), undefined);
  const a = (await login(owner))!,
    b = (await login(reader))!;
  const me = await api(a, "me"),
    other = await api(b, "me");
  assert.equal(other.email, reader);
  assert.notEqual(me.id, other.id);
  assert.equal((await api(a, "devices")).devices.length, 1);
  await api(b, "devices/" + me.session + "/remove", {}, 404);
  await api(b, "settings", { searches: 0 }, 409, me.session);
  await api(a, "settings", { searches: 17 });
  assert.equal((await api(b, "settings")).limits.searches, 200);
  const stream = await send(b, "events");
  let received = "";
  stream.on("data", (chunk) => (received += chunk));
  const body = {
    text: "https://example.org/same",
    requestId: "9b3bc000-545e-42e0-b2c7-44227964d927",
    userId: me.id,
  };
  const id = (await api(a, "save", body)).saved[0].id;
  assert.equal((await api(b, "desk?userId=primary")).rows.length, 0);
  await api(b, "story/" + id, undefined, 404);
  for (const action of [
    "follow",
    "delete",
    "restore",
    "refresh",
    "ask",
    "seen",
    "forget",
    "text",
    "again",
    "move",
  ])
    await api(b, "story/" + id + "/" + action, { question: "Is this private?", userId: me.id }, 404);
  const second = (await api(b, "save", body)).saved[0].id;
  assert.notEqual(second, id);
  assert.equal((await api(a, "story/" + id)).id, id);
  await api(a, "story/" + id + "/delete", {});
  assert.equal((await api(b, "story/" + second)).id, second);
  const ended = once(stream, "end");
  await api(b, "auth/logout", {});
  await ended;
  assert(received.includes(second));
  assert(!received.includes(id));
  await api(b, "desk", undefined, 401);
  await api(a, "desk");
});

test("one worker shares four story slots fairly and dispatches events to the correct desk", async (t) => {
  const db = new Store(join(home(t), "desk.db"), Date.now, owner);
  db.manage("add", reader);
  const other = db.forUser(db.identify(reader, "reader-id")!);
  const starts: string[] = [],
    events: string[] = [];
  const processor: Processor = {
    async step(_, s, signal) {
      starts.push(s.id);
      await once(signal, "abort");
      return "DONE";
    },
    async answer() {},
  };
  const mine = new Mutations(db, () => {}),
    theirs = new Mutations(other, () => {});
  for (let i = 0; i < 5; i++) mine.save({ text: "https://example.org/a" + i });
  const id = theirs.save({ text: "https://example.org/b" }).saved[0]!.id;
  const worker = new Worker(db, processor, () => {});
  worker.add(other, processor, (item) => events.push(item));
  t.after(async () => {
    await worker.stop();
    db.close();
  });
  worker.start();
  await t.waitFor(() => assert.equal(starts.length, 4));
  assert.equal(starts[1], id);
  assert.deepEqual(events, [id]);
});

test("hosted administration requires the writer lock and preserves disabled accounts", (t) => {
  const root = home(t),
    dir = join(root, "parallax"),
    config = join(dir, "google"),
    file = join(dir, "desk.db");
  mkdirSync(config, { recursive: true });
  const origin = "https://desk.example";
  writeFileSync(join(config, "owner-email"), owner);
  writeFileSync(
    join(config, "client.json"),
    JSON.stringify({
      web: {
        client_id: "example.apps.googleusercontent.com",
        client_secret: "fixture",
        redirect_uris: [origin + "/api/v1/auth/google/callback"],
      },
    }),
  );
  const run = (...args: string[]) =>
    spawnSync(process.execPath, ["dist/src/main.js", "users", ...args], {
      env: { XDG_CONFIG_HOME: root, XDG_DATA_HOME: root, PARALLAX_ORIGIN: origin },
      encoding: "utf8",
    });
  const db = new Store(file, Date.now, owner);
  try {
    assert.notEqual(run("add", reader).status, 0);
  } finally {
    db.close();
  }
  assert.equal(run("add", reader).status, 0);
  assert.notEqual(run("add", reader).status, 0);
  assert.notEqual(run("disable", owner).status, 0);
  assert.equal(run("disable", reader).status, 0);
  assert.match(run("list").stdout, /reader@gmail.com disabled/);
  assert.equal(run("enable", reader).status, 0);
  assert.match(run("list").stdout, /reader@gmail.com enabled/);
});

test("provider throttles cross desks while charges stay with the initiating reader", async (t) => {
  const dir = home(t),
    file = join(dir, "desk.db");
  const db = new Store(file, Date.now, owner);
  t.after(() => db.close());
  db.manage("add", reader);
  const second = db.forUser(db.identify(reader, "reader-sub")!);
  const command = join(dir, "fake-cli");
  writeFileSync(command, "#!/bin/sh\ncat >/dev/null\necho 'rate_limit_exceeded' >&2\nexit 1\n", {
    mode: 0o700,
  });
  const queue = new CodexQueue(),
    signal = new AbortController().signal;
  const first = new Codex(db, { command, queue }),
    other = new Codex(second, { command, queue });
  await Promise.all([
    assert.rejects(other.ask("name", "reader", signal), Limit),
    assert.rejects(first.ask("name", "owner", signal), Limit),
  ]);
  const account = new MonidAccount();
  let requests = 0;
  const send = async (url: unknown) => {
    requests++;
    return String(url).endsWith("inspect")
      ? Response.json({ price: { type: "PER_CALL", amount: { currency: "USD", value: 0 } } })
      : Response.json({}, { status: 429 });
  };
  for (const store of [db, second]) {
    await assert.rejects(new Monid(store, () => "fixture", send, account).run("search", {}, signal), Limit);
  }
  assert.equal(requests, 2);
  const a = readSnapshot(file, Date.now(), db.userId).calls,
    b = readSnapshot(file, Date.now(), second.userId).calls;
  assert.equal(a.searches.day, 1);
  assert.equal(b.searches.day, 0);
  assert.equal(a["AI requests"].day, 0);
  assert.equal(b["AI requests"].day, 1);
});
