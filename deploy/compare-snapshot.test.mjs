import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { copyFileSync, mkdtempSync, rmSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";
import { backup, restore } from "../server/dist/src/backup.js";
import { populate } from "../server/dist/test/fixtures.js";

test("restore a populated desk and reject changed contents without logging private data", (t) => {
  const dir = mkdtempSync(join(tmpdir(), "desk-verify-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const file = join(dir, "desk.db");
  const snapshot = join(dir, "snapshot.db");
  const restored = join(dir, "restored", "desk.db");
  populate(file);
  const source = new DatabaseSync(file);
  try {
    source.exec(`PRAGMA journal_mode=WAL;
      UPDATE owned_story SET body=json_set(body, '$.asked', json('[{"id":31,"text":"What happened?","askedAt":123}]'));
      INSERT INTO call VALUES ('local', 'AI requests', 123), ('local','AI requests', 123);
      INSERT INTO setting VALUES ('local', 'limits', '{"searches":123}');`);
    backup(file, snapshot);
    // An active desk can keep writing after the snapshot.
    source.exec("INSERT INTO call VALUES ('local', 'searches', 125)");
    restore(snapshot, restored);
  } finally {
    source.close();
  }
  const run = () =>
    spawnSync(process.execPath, [join(import.meta.dirname, "compare-snapshot.mjs"), snapshot, restored], {
      encoding: "utf8",
    });
  const match = run();
  assert.equal(match.status, 0, match.stderr);
  assert.match(match.stdout, /call: 2/);
  assert.match(match.stdout, /questions: [1-9]/);

  for (const sql of [
    "UPDATE owned_story SET body = json_set(body, '$.headline', 'never-log-this')",
    "UPDATE job SET attempts=attempts+1",
    "UPDATE setting SET body='never-log-this'",
    "DELETE FROM call WHERE rowid=(SELECT min(rowid) FROM call)",
    "INSERT INTO call VALUES ('local', 'AI requests', 123)",
    "UPDATE user SET enabled=0",
    "PRAGMA user_version=999",
    "CREATE TABLE extra (id TEXT)",
  ]) {
    const db = new DatabaseSync(restored);
    try {
      db.exec(sql);
    } finally {
      db.close();
    }
    const mismatch = run();
    assert.equal(mismatch.status, 1, sql);
    assert.doesNotMatch(mismatch.stdout + mismatch.stderr, /never-log-this/);
    // Restore the unmodified file for the next independent corruption case.
    copyFileSync(snapshot, restored);
  }
});
