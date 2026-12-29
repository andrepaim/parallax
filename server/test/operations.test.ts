import assert from "node:assert/strict";
import { test } from "node:test";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { mkdtempSync, rmSync, existsSync, writeFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { backup, restore } from "../src/backup.js";
import { Store } from "../src/store.js";
import { Mutations } from "../src/mutations.js";
import { readSnapshot } from "../src/ledger.js";

test("backup includes WAL, preserves retries and ledger and refuses to overwrite data", (t) => {
  const dir = mkdtempSync(join(tmpdir(), "desk-snapshot-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const file = join(dir, "parallax", "desk.db"),
    copy = join(dir, "backup.db"),
    dest = join(dir, "restore", "desk.db");
  const first = new Store(file);
  const data = { requestId: "d1431e04-d7c0-48f6-a999-816cbc6be85a", text: "https://example.com/story" };
  const result = new Mutations(first, () => {}).save(data);
  try {
    first.take("searches");
    assert(existsSync(file + "-wal"));
    backup(file, copy);
    first.take("searches");
    assert.throws(() => backup(file, copy));
    assert.throws(() => restore(copy, file));
  } finally {
    first.close();
  }
  const corrupt = join(dir, "bad.db");
  writeFileSync(corrupt, "broken");
  assert.throws(() => restore(corrupt, dest));
  assert(!existsSync(dest));
  restore(copy, dest);
  assert.throws(() => restore(copy, dest));
  const restored = new Store(dest);
  try {
    assert.deepEqual(new Mutations(restored, () => {}).save(data), result);
    assert.equal(restored.jobs().length, 1);
    assert.equal(readSnapshot(dest).calls.searches.day, 1);
  } finally {
    restored.close();
  }
});

test("a process killed after a reservation leaves the last job and charge durable", (t) => {
  const dir = mkdtempSync(join(tmpdir(), "desk-kill-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const file = join(dir, "desk.db");
  const run = spawnSync(process.execPath, [
    "--input-type=module",
    "-e",
    [
      'import {Store} from "./dist/src/store.js";',
      'import {Mutations} from "./dist/src/mutations.js";',
      "const db=new Store(process.argv[1]);",
      'new Mutations(db,()=>{}).save({text:"https://example.org/one"});',
      'db.take("AI requests");db.db.exec("BEGIN; DELETE FROM job");',
      'process.kill(process.pid,"SIGKILL")',
    ].join("\n"),
    file,
  ]);
  assert.equal(run.signal, "SIGKILL", run.stderr.toString());
  const store = new Store(file);
  try {
    assert.equal(store.jobs()[0]?.step, "OPEN");
    assert.equal(readSnapshot(file).calls["AI requests"].day, 1);
  } finally {
    store.close();
  }
});

test("an unsupported database cannot be served or backed up as a compatible desk", (t) => {
  const dir = mkdtempSync(join(tmpdir(), "desk-version-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const file = join(dir, "desk.db");
  const store = new Store(file);
  store.db.exec("PRAGMA user_version=999");
  store.close();
  assert.throws(() => new Store(file), /Unsupported desk schema/);
  assert.throws(() => backup(file, join(dir, "invalid.db")), /Unsupported desk schema/);
  assert(!existsSync(join(dir, "invalid.db")));
});
