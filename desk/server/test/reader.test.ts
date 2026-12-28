import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { once } from "node:events";
import { existsSync, mkdtempSync, rmSync } from "node:fs";
import { get } from "node:http";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test, type TestContext } from "node:test";
import { readSnapshot, report } from "../src/ledger.js";
import { listenLocal } from "../src/server.js";

function directory(t: TestContext) {
  const dir = mkdtempSync(join(tmpdir(), "desk-test-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  return dir;
}

function fixture(t: TestContext) {
  const file = join(directory(t), "desk.db");
  const writer = new DatabaseSync(file);
  writer.exec(`
    PRAGMA journal_mode=WAL;
    CREATE TABLE setting(name TEXT PRIMARY KEY, body TEXT NOT NULL);
    CREATE TABLE call(bucket TEXT NOT NULL, at INTEGER NOT NULL);
  `);
  t.after(() => writer.close());
  return { file, writer };
}

test("each rolling window excludes calls at its exact lower boundary", t => {
  const { file, writer } = fixture(t);
  const now = 1_800_000_000_000;
  const insert = writer.prepare("INSERT INTO call VALUES (?, ?)");
  for (const age of [0, 59_999, 60_000, 3_599_999, 3_600_000, 86_399_999, 86_400_000]) {
    insert.run("AI requests", now - age);
  }
  insert.run("social", now);
  insert.run("pages", now - 100_000);
  insert.run("searches", now - 4_000_000);
  assert.equal(report(readSnapshot(file, now)), [
    "AI requests minute/hour/day=2/4/6",
    "searches minute/hour/day=0/0/1",
    "pages minute/hour/day=0/1/1",
    "social minute/hour/day=1/1/1",
    "Daily limits: Settings(searches=200, aiRequests=200)",
  ].join("\n"));
});

test("an open writer can commit usage and settings together between reads", t => {
  const { file, writer } = fixture(t);
  writer.exec(`BEGIN IMMEDIATE;
    INSERT INTO setting VALUES ('limits', '{"searches":0,"aiRequests":2000,"private":"hidden"}');`);
  writer.prepare("INSERT INTO call VALUES ('AI requests', ?)").run(Date.now());
  const before = readSnapshot(file);
  assert.equal(before.calls["AI requests"].day, 0);
  assert.equal(before.limits.searches, 200);
  writer.exec("COMMIT");
  const after = readSnapshot(file);
  assert.equal(after.calls["AI requests"].day, 1);
  assert.deepEqual(after.limits, { searches: 0, aiRequests: 2000 });
  assert.equal(writer.prepare("PRAGMA wal_checkpoint(TRUNCATE)").get()?.busy, 0);
});

test("bad stored settings never silently restore default limits", t => {
  const { file, writer } = fixture(t);
  for (const body of ["{", "null", "{}", '{"searches":-1,"aiRequests":20}',
    '{"searches":0,"aiRequests":2001}', '{"searches":"1","aiRequests":2}', '{"searches":2.5,"aiRequests":2}']) {
    writer.prepare("INSERT OR REPLACE INTO setting VALUES ('limits', ?)").run(body);
    assert.throws(() => readSnapshot(file));
  }
});

async function local(t: TestContext, file: string) {
  const server = listenLocal(file, 0);
  await once(server, "listening");
  t.after(() => server.close());
  const addr = server.address();
  assert(addr && typeof addr === "object");
  assert.equal(addr.address, "127.0.0.1");
  return `http://127.0.0.1:${addr.port}`;
}

test("health is independent of storage and a missing ledger stays missing", async t => {
  const file = join(directory(t), "desk.db");
  const base = await local(t, file);
  const health = await fetch(base + "/api/v1/health");
  assert.equal(health.status, 200);
  assert.deepEqual(await health.json(), { ok: true });
  const response = await fetch(base + "/api/v1/settings");
  assert.equal(response.status, 503);
  assert.deepEqual(await response.json(), { code: "ledger_unavailable", error: "Cannot read desk usage." });
  assert(!existsSync(file));
});

test("both settings paths return only the local capabilities, limits and usage", async t => {
  const { file, writer } = fixture(t);
  const base = await local(t, file);
  writer.exec(`INSERT INTO setting VALUES ('limits', '{"searches":11,"aiRequests":0,"key":"secret"}')`);
  for (const bucket of ["AI requests", "social", "social", "pages"]) {
    writer.prepare("INSERT INTO call VALUES (?, ?)").run(bucket, Date.now());
  }
  for (const path of ["/api/settings", "/api/v1/settings"]) {
    const response = await fetch(base + path, { headers: { Origin: base } });
    assert.equal(response.status, 200);
    assert.equal(response.headers.get("cache-control"), "no-store");
    assert.deepEqual(await response.json(), {
      limits: { searches: 11, aiRequests: 0 }, used: { aiRequests: 1, searches: 0, social: 2 },
      search: false, googleSignIn: false,
    });
  }
});

test("refuse foreign hosts, origins, writes and unimplemented paths", async t => {
  const { file } = fixture(t);
  const base = await local(t, file);
  const url = base + "/api/settings";
  const hostStatus = await new Promise(resolve => {
    get(url, { headers: { host: "foreign.example" } }, res => {
      res.resume();
      resolve(res.statusCode);
    });
  });
  assert.equal(hostStatus, 403);
  for (const origin of ["null", "https://foreign.example", base + ".example"]) {
    assert.equal((await fetch(url, { headers: { origin } })).status, 403);
  }
  assert.equal((await fetch(url, { method: "POST", headers: { origin: base } })).status, 405);
  assert.equal((await fetch(base + "/api/desk")).status, 404);
  assert.equal((await fetch(base + "/desk.db")).status, 404);
});

test("CLI refuses hosted mode and bad ports and never creates a missing ledger", t => {
  const home = directory(t);
  const run = (args: string[], env = {}) => spawnSync(process.execPath, ["dist/src/main.js", ...args], {
    env: { XDG_DATA_HOME: home, ...env }, encoding: "utf8", timeout: 3000,
  });
  assert.equal(run(["serve"], { PARALLAX_ORIGIN: "https://desk.example" }).status, 2);
  assert.equal(run(["serve"], { PARALLAX_BIND: "0.0.0.0" }).status, 2);
  for (const port of ["0", "80", "65536", "1e4"]) assert.equal(run(["serve", port]).status, 2);
  const failed = run(["phase0", "snapshot"]);
  assert.equal(failed.status, 1);
  assert.equal(failed.stdout, "");
  assert(!failed.stderr.includes(home));
  assert(!existsSync(join(home, "parallax")));
});
