import type { DatabaseSync } from "node:sqlite";
import { storedStory, jobStep } from "./model.js";
import { limits } from "./ledger.js";

export const gmail = /^[a-z0-9.]+@gmail\.com$/;

function version(db: DatabaseSync) {
  const n = db.prepare("PRAGMA user_version").get()?.user_version;
  if (n !== 0 && n !== 1) throw Error("Unsupported desk schema");
  return n;
}

// Keep validation read-only. A candidate image checks and snapshots the old
// schema before the writer is allowed to migrate it.
export function validate(db: DatabaseSync) {
  const legacy = version(db) === 0;
  if (
    db.prepare("PRAGMA quick_check").get()?.quick_check !== "ok" ||
    db.prepare("PRAGMA foreign_key_check").get()
  )
    throw Error("Invalid database");
  const table = legacy ? "story" : "owned_story";
  for (const row of db.prepare(`SELECT id,body,link,saved_at,deleted_at FROM ${table}`).iterate()) {
    const s = storedStory.parse(JSON.parse(String(row.body)));
    if (s.id !== row.id || !/^[-\w]+$/.test(s.id) || s.savedAt !== row.saved_at) throw Error("Invalid story");
  }
  for (const j of db.prepare("SELECT story,step,run_at,attempts FROM job").iterate()) {
    jobStep.parse(j.step);
    if (!Number.isSafeInteger(j.run_at) || !Number.isSafeInteger(j.attempts)) throw Error("Invalid job");
  }
  db.prepare("SELECT bucket,at FROM call LIMIT 1").get();
  if (legacy) {
    limits(db, null);
    return;
  }
  const users = db.prepare("SELECT id,email,enabled,google_sub FROM user").all();
  const local = users.some((u) => u.id === "local");
  if (
    (local && users.length !== 1) ||
    !users.some((u) => u.id === (local ? "local" : "primary") && u.enabled === 1)
  )
    throw Error("Invalid desk owner");
  for (const user of users) {
    if (local ? user.email !== null || user.google_sub !== null : !gmail.test(String(user.email)))
      throw Error("Invalid account");
    limits(db, String(user.id));
  }
  for (const name of ["owned_story", "call", "setting", "request"])
    if (
      db
        .prepare(`SELECT 1 FROM ${name} t LEFT JOIN user u ON u.id=t.user_id WHERE u.id IS NULL LIMIT 1`)
        .get()
    )
      throw Error("Unowned data");
}

export function initialize(db: DatabaseSync, existing: boolean, owner?: string) {
  if (owner !== undefined && !gmail.test(owner)) throw Error("Invalid owner");
  if (existing) validate(db);
  if (version(db) === 1) {
    const row = db.prepare("SELECT email FROM user WHERE id=?").get(owner ? "primary" : "local");
    if (!row || row.email !== (owner ?? null)) throw Error("Incorrect owner or login mode");
    return;
  }
  const id = owner ? "primary" : "local";
  db.exec("BEGIN IMMEDIATE");
  try {
    // Renaming the story table also makes pre-versioning readers fail closed.
    db.exec(`
      CREATE TABLE user(id TEXT PRIMARY KEY NOT NULL, email TEXT UNIQUE, google_sub TEXT UNIQUE,
        enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),
        created_at INTEGER NOT NULL, last_login_at INTEGER,
        CHECK((id='local')=(email IS NULL)));
      CREATE TABLE owned_story(id TEXT PRIMARY KEY NOT NULL, user_id TEXT NOT NULL REFERENCES user(id),
        link TEXT, saved_at INTEGER NOT NULL, deleted_at INTEGER, body TEXT NOT NULL, UNIQUE(user_id,link));
      CREATE INDEX story_user_saved ON owned_story(user_id,saved_at DESC);
    `);
    db.prepare("INSERT INTO user(id,email,created_at) VALUES(?,?,?)").run(id, owner ?? null, Date.now());
    const retries =
      existing && db.prepare("SELECT 1 FROM sqlite_schema WHERE type='table' AND name='request'").get();
    if (existing) {
      db.prepare("INSERT INTO owned_story SELECT id,?,link,saved_at,deleted_at,body FROM story").run(id);
      for (const name of ["job", "call", "setting", ...(retries ? ["request"] : [])])
        db.exec(`ALTER TABLE ${name} RENAME TO old_${name}`);
    }
    db.exec(`
      CREATE TABLE job(story TEXT PRIMARY KEY NOT NULL REFERENCES owned_story(id) ON DELETE CASCADE,
        step TEXT NOT NULL,run_at INTEGER NOT NULL,attempts INTEGER NOT NULL);
      CREATE TABLE call(user_id TEXT NOT NULL REFERENCES user(id),bucket TEXT NOT NULL,at INTEGER NOT NULL);
      CREATE INDEX call_user_bucket_at ON call(user_id,bucket,at);
      CREATE TABLE setting(user_id TEXT NOT NULL REFERENCES user(id),name TEXT NOT NULL,body TEXT NOT NULL,
        PRIMARY KEY(user_id,name));
      CREATE TABLE request(user_id TEXT NOT NULL REFERENCES user(id),id TEXT NOT NULL,fingerprint TEXT NOT NULL,
        result TEXT NOT NULL,at INTEGER NOT NULL, PRIMARY KEY(user_id,id));
      CREATE INDEX request_user_at ON request(user_id,at);
    `);
    if (existing) {
      db.exec(
        "INSERT INTO job SELECT story,step,run_at,attempts FROM old_job; DROP TABLE old_job; DROP TABLE story;",
      );
      for (const [name, fields] of Object.entries({
        call: "bucket,at",
        setting: "name,body",
        ...(retries ? { request: "id,fingerprint,result,at" } : {}),
      })) {
        db.prepare(`INSERT INTO ${name} SELECT ?,${fields} FROM old_${name}`).run(id);
        db.exec(`DROP TABLE old_${name}`);
      }
    }
    db.exec("PRAGMA user_version=1");
    validate(db);
    db.exec("COMMIT");
  } catch (error) {
    db.exec("ROLLBACK");
    throw error;
  }
}
