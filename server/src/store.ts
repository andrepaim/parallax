import { DatabaseSync } from "node:sqlite";
import { closeSync, mkdirSync, openSync, statSync, fstatSync, existsSync, chmodSync } from "node:fs";
import { dirname, join } from "node:path";
import { createHash } from "node:crypto";
import koffi from "koffi";
import { jobStep, storedStory, type Story, type Job } from "./model.js";
import { Problem } from "./http.js";
import { limits, type Snapshot } from "./ledger.js";

export const day = 86400000;
export class Limit extends Error {
  constructor(
    readonly bucket: string,
    readonly retryAt: number,
  ) {
    super("The limit for " + bucket + " has been reached.");
  }
}

// Linux lockf(F_TLOCK) takes a nonblocking POSIX record lock.
// Never open a second descriptor for this inode within the process.
const owners = new Set<string>();
export function exclusive(file: string) {
  if (process.platform !== "linux") throw Error("The writer requires Linux");
  const dir = dirname(file);
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  const lock = join(dir, "desk.lock");
  const key = (s: NonNullable<ReturnType<typeof statSync>>) => s.dev + ":" + s.ino;
  if (existsSync(lock) && owners.has(key(statSync(lock)))) throw Error("Desk already open");
  const fd = openSync(lock, "a+", 0o600);
  const name = key(fstatSync(fd));
  try {
    const lockf = koffi.load(null).func("int lockf(int, int, int64_t)");
    if (lockf(fd, 2, 0) !== 0) throw Error("Desk already open");
    owners.add(name);
  } catch (error) {
    closeSync(fd);
    throw error;
  }
  return () => {
    if (owners.delete(name)) closeSync(fd);
  };
}

export type Task = Job & { id: string; attempts: number };
export function validate(db: DatabaseSync) {
  if (db.prepare("PRAGMA user_version").get()?.user_version !== 0)
    throw Error("Unsupported desk schema");
  if (
    db.prepare("PRAGMA quick_check").get()?.quick_check !== "ok" ||
    db.prepare("PRAGMA foreign_key_check").get()
  )
    throw Error("Invalid database");
  const rows = db.prepare("SELECT id,body,link,saved_at,deleted_at FROM story");
  for (const row of rows.iterate()) {
    const s = storedStory.parse(JSON.parse(String(row.body)));
    if (s.id !== row.id || !/^[-\w]+$/.test(s.id) || s.savedAt !== row.saved_at) throw Error("Invalid story");
  }
  for (const j of db.prepare("select story,step,run_at,attempts from job").iterate()) {
    jobStep.parse(j.step);
    if (!Number.isSafeInteger(j.run_at) || !Number.isSafeInteger(j.attempts)) throw Error("Invalid job");
  }
  db.prepare("select bucket,at from call limit 1").get();
  limits(db);
}

export class Store {
  readonly db: DatabaseSync;
  private release: () => void;
  constructor(
    readonly file: string,
    readonly clock = Date.now,
  ) {
    this.release = exclusive(file);
    const existing = existsSync(file);
    try {
      this.db = new DatabaseSync(file, { timeout: 5000 });
      try {
        chmodSync(file, 0o600);
        if (existing) validate(this.db);
        this.db.exec(`PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL; PRAGMA foreign_keys=ON;
       BEGIN IMMEDIATE;
       CREATE TABLE IF NOT EXISTS story(id TEXT PRIMARY KEY,link TEXT UNIQUE,saved_at INTEGER NOT NULL,deleted_at INTEGER,body TEXT NOT NULL);
       CREATE TABLE IF NOT EXISTS job(story TEXT PRIMARY KEY REFERENCES story(id) ON DELETE CASCADE,step TEXT NOT NULL,run_at INTEGER NOT NULL,attempts INTEGER NOT NULL);
       CREATE TABLE IF NOT EXISTS call(bucket TEXT NOT NULL,at INTEGER NOT NULL);
       CREATE INDEX IF NOT EXISTS call_at ON call(bucket,at);
       CREATE TABLE IF NOT EXISTS setting(name TEXT PRIMARY KEY,body TEXT NOT NULL);
       CREATE TABLE IF NOT EXISTS request(id TEXT PRIMARY KEY,fingerprint TEXT NOT NULL,result TEXT NOT NULL,at INTEGER NOT NULL);
       COMMIT;`);
      } catch (e) {
        this.db.close();
        throw e;
      }
    } catch (e) {
      this.release();
      throw e;
    }
  }
  close() {
    this.db.close();
    this.release();
  }
  transaction<T>(run: () => T) {
    this.db.exec("BEGIN IMMEDIATE");
    try {
      const result = run();
      if (result instanceof Promise) throw Error("Asynchronous SQLite transaction");
      this.db.exec("COMMIT");
      return result;
    } catch (e) {
      this.db.exec("ROLLBACK");
      throw e;
    }
  }
  purge() {
    const cutoff = this.clock() - 7 * day;
    this.transaction(() => {
      for (const sql of [
        "DELETE FROM story WHERE deleted_at<?",
        "DELETE FROM call WHERE at<?",
        "DELETE FROM request WHERE at<=?",
      ])
        this.db.prepare(sql).run(cutoff);
    });
  }
  get(id: string) {
    const row = this.db.prepare("SELECT body FROM story WHERE id=? AND deleted_at IS NULL").get(id);
    return row && storedStory.parse(JSON.parse(String(row.body)));
  }
  put(s: Story) {
    this.db
      .prepare("UPDATE story SET body=? WHERE id=? AND deleted_at IS NULL")
      .run(JSON.stringify(storedStory.parse(s)), s.id);
  }
  schedule(id: string, step?: Job["step"], at = this.clock(), attempts = 0) {
    if (!step) this.db.prepare("DELETE FROM job WHERE story=?").run(id);
    else
      this.db
        .prepare("INSERT OR REPLACE INTO job(story,step,run_at,attempts) VALUES(?,?,?,?)")
        .run(id, step, at, attempts);
  }
  jobs(): Task[] {
    return this.db
      .prepare(
        "SELECT job.* FROM job JOIN story ON story.id=job.story WHERE deleted_at IS NULL ORDER BY run_at",
      )
      .all()
      .map((j) => ({
        id: String(j.story),
        step: jobStep.parse(j.step),
        runAt: Number(j.run_at),
        attempts: Number(j.attempts),
      }));
  }
  pending() {
    return this.db
      .prepare(
        `SELECT story.id, json_extract(q.value,'$.id') AS question
   FROM story, json_each(story.body,'$.asked') q WHERE deleted_at IS NULL
   AND json_extract(q.value,'$.askedAt') > coalesce(json_extract(q.value,'$.answeredAt'),0)
   AND coalesce(json_extract(q.value,'$.problem'),'')=''`,
      )
      .all()
      .map((row) => ({ id: String(row.id), question: Number(row.question) }));
  }
  once<T>(key: unknown, parts: string[], apply: () => T) {
    return this.transaction(() => {
      if (key === undefined) return apply();
      if (
        typeof key !== "string" ||
        !/^([a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})$/i.test(key)
      )
        throw new Problem(400, "invalid_id", "Send a UUID.");
      const now = this.clock();
      this.db.prepare("DELETE FROM request WHERE at<=?").run(now - 7 * day);
      const fp = createHash("sha256").update(JSON.stringify(parts)).digest("hex");
      const prior = this.db.prepare("SELECT fingerprint,result FROM request WHERE id=?").get(key);
      if (prior) {
        if (prior.fingerprint !== fp)
          throw new Problem(409, "request_conflict", "Submission ID already used.");
        return JSON.parse(String(prior.result)) as T;
      }
      const result = apply();
      this.db
        .prepare("INSERT INTO request(id,fingerprint,result,at) VALUES(?,?,?,?)")
        .run(key, fp, JSON.stringify(result), now);
      return result;
    });
  }
  take(bucket: keyof Snapshot["calls"], amount = 1) {
    this.transaction(() => {
      const now = this.clock(),
        settings = limits(this.db);
      const windows: Record<typeof bucket, number[][]> = {
        searches: [
          [60000, 25],
          [3600000, 400],
          [day, settings.searches],
        ],
        "AI requests": [],
        pages: [
          [60000, 120],
          [day, 800],
        ],
        social: [
          [3600000, 45],
          [day, 180],
        ],
      };
      if (!Number.isSafeInteger(amount) || amount < 1 || amount > 10) throw Error("Invalid reservation");
      for (const [window, max] of windows[bucket] as [number, number][]) {
        const row = this.db
          .prepare("SELECT COUNT(*) AS n, MIN(at) AS oldest FROM call WHERE bucket=? AND at>?")
          .get(bucket, now - window)!;
        if (Number(row.n) + amount > max) throw new Limit(bucket, Number(row.oldest ?? now) + window);
      }
      const insert = this.db.prepare("INSERT INTO call(bucket,at) VALUES (?,?)");
      for (let i = 0; i < amount; i++) insert.run(bucket, now);
    });
  }
}
