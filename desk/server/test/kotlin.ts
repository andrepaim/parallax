import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, rmSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";

test("Kotlin and Node produce identical snapshots on a Kotlin desk including uncheckpointed WAL", t => {
  const home = mkdtempSync(join(tmpdir(), "desk-reference-"));
  t.after(() => rmSync(home, { recursive: true, force: true }));
  const env = { ...process.env, XDG_DATA_HOME: home, XDG_CONFIG_HOME: home };
  const kotlin = "../build/install/parallax-desk/bin/parallax-desk";
  const reference = (action: string) =>
    execFileSync(kotlin, ["phase0", action], { env, encoding: "utf8", timeout: 15_000 });
  const snapshot = () =>
    execFileSync(process.execPath, ["dist/src/main.js", "phase0", "snapshot"], { env, encoding: "utf8", timeout: 5000 });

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
  assert.match(expected, /searches=17, aiRequests=23/);
  assert.equal(snapshot(), expected);
});
