import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { once } from "node:events";
import { mkdtempSync, readFileSync, rmSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";
import { listenLocal } from "../src/server.js";

test("Kotlin and Node produce identical snapshots on a Kotlin desk including uncheckpointed WAL", (t) => {
  const home = mkdtempSync(join(tmpdir(), "desk-reference-"));
  t.after(() => rmSync(home, { recursive: true, force: true }));
  const env = { ...process.env, XDG_DATA_HOME: home, XDG_CONFIG_HOME: home };
  const kotlin = "../build/install/parallax-desk/bin/parallax-desk";
  const reference = (action: string) =>
    execFileSync(kotlin, ["phase0", action], { env, encoding: "utf8", timeout: 15_000 });
  const snapshot = () =>
    execFileSync(process.execPath, ["dist/src/main.js", "phase0", "snapshot"], {
      env,
      encoding: "utf8",
      timeout: 5000,
    });

  const fresh = reference("usage");
  assert.equal(snapshot(), fresh);
  const file = join(home, "parallax", "desk.db");
  const db = new DatabaseSync(file);
  t.after(() => db.close());
  db.exec(`PRAGMA wal_autocheckpoint=0;
    INSERT INTO setting VALUES ('limits', '{"searches":17,"aiRequests":23}')`);
  const now = Date.now();
  const add = db.prepare("INSERT INTO call VALUES (?, ?)");
  add.run("AI requests", now);
  add.run("searches", now - 600_000);
  add.run("pages", now - 7_200_000);
  add.run("social", now - 90_000_000);
  assert(statSync(file + "-wal").size > 0);
  const expected = reference("snapshot");
  assert.match(expected, /AI requests minute\/hour\/day=1\/1\/1/);
  assert.match(expected, /searches=17\)/);
  assert.equal(snapshot(), expected);
});

test("Kotlin and TypeScript return identical desk and story JSON at the same time", async (t) => {
  const folder = "../build/read-contract";
  const expected = JSON.parse(readFileSync(join(folder, "replies.json"), "utf8"));
  const server = listenLocal(join(folder, "fixture.db"), 0, () => expected.at);
  await once(server, "listening");
  t.after(() => server.close());
  const address = server.address();
  assert(address && typeof address === "object");
  const base = "http://127.0.0.1:" + address.port;
  for (const path of ["/api", "/api/v1"]) {
    const list = await fetch(base + path + "/desk");
    assert.equal(list.status, 200);
    assert.deepEqual(await list.json(), expected.desk);
    for (const [id, story] of Object.entries(expected.stories)) {
      const response = await fetch(base + path + "/story/" + id);
      assert.equal(response.status, 200);
      assert.deepEqual(await response.json(), story);
    }
    for (const id of ["removed", "missing"]) {
      assert.equal((await fetch(base + path + "/story/" + id)).status, 404);
    }
  }
});

test("Linux writer lock excludes Kotlin, then Kotlin reopens TypeScript data", async (t) => {
  const { Store } = await import("../src/store.js");
  const { Mutations } = await import("../src/mutations.js");
  const home = mkdtempSync(join(tmpdir(), "desk-lock-"));
  t.after(() => rmSync(home, { recursive: true, force: true }));
  const store = new Store(join(home, "parallax", "desk.db"));
  const run = () =>
    execFileSync("../build/install/parallax-desk/bin/parallax-desk", ["phase0", "usage"], {
      env: { ...process.env, XDG_DATA_HOME: home },
      encoding: "utf8",
      stdio: "pipe",
      timeout: 10000,
    });
  try {
    new Mutations(store, () => {}).save({ text: "https://example.org/test" });
    store.take("social");
    assert.throws(run, /Stop Parallax/);
  } finally {
    store.close();
  }
  assert.match(run(), /social minute\/hour\/day=1\/1\/1/);
});

test("Kotlin can resume a TypeScript restore without losing questions, jobs, retries or usage", async (t) => {
  const { Store } = await import("../src/store.js");
  const { Mutations } = await import("../src/mutations.js");
  const { backup, restore } = await import("../src/backup.js");
  const dir = mkdtempSync(join(tmpdir(), "desk-rollback-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const file = join(dir, "origin", "desk.db");
  const snapshot = join(dir, "backup.db");
  const target = join(dir, "restored", "desk.db");
  const now = () => 1800000000000;
  restore("../build/read-contract/fixture.db", file);
  const store = new Store(file, now);
  const data = { requestId: "2cb005ac-3a6d-4d1b-8147-5e49a68149c2", question: "Does this survive rollback?" };
  let saved;
  try {
    const api = new Mutations(store, () => {});
    saved = api.ask("quarry", data);
    api.settings({ searches: 123 });
    store.take("AI requests", 2);
    store.schedule("quarry", "READ_MORE", now() + 123, 2);
    backup(file, snapshot);
  } finally {
    store.close();
  }
  restore(snapshot, target);
  execFileSync("java", [
    "-cp", "../build/classes/kotlin/test:../build/install/parallax-desk/lib/*",
    "dev.parallax.desk.RollbackContract", target,
  ], { timeout: 15000 });
  const reopened = new Store(target, now);
  try {
    assert.equal(reopened.get("quarry")?.seenAt, now() + 456);
    assert.equal(reopened.db.prepare("SELECT count(*) n FROM call WHERE bucket='AI requests'").get()?.n, 3);
    assert.deepEqual(new Mutations(reopened, () => {}).ask("quarry", data), saved);
    assert.equal(reopened.get("quarry")?.asked.filter((q) => q.text === data.question).length, 1);
    assert.equal(reopened.jobs().find((j) => j.id === "quarry")?.attempts, 2);
  } finally {
    reopened.close();
  }
});
