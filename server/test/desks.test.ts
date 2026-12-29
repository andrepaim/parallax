import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { mkdtempSync, rmSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { DatabaseSync } from "node:sqlite";
import { Store } from "../src/store.js";
import { Mutations } from "../src/mutations.js";
import { backup, restore } from "../src/backup.js";
import { readSnapshot } from "../src/ledger.js";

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
