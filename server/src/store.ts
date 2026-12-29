import { DatabaseSync } from "node:sqlite";
import { closeSync, mkdirSync, openSync, statSync, fstatSync, existsSync, chmodSync } from "node:fs";
import { dirname, join } from "node:path";
import { createHash, randomUUID } from "node:crypto";
import koffi from "koffi";
import { jobStep, storedStory, type Story, type Job } from "./model.js";
import { gmail, initialize } from "./schema.js";
export { validate } from "./schema.js";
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
export class UserStore {
  constructor(
    readonly file: string,
    readonly clock: () => number,
    protected readonly connection: DatabaseSync,
    readonly userId: string,
  ) {}
  existing(link: string) {
    const prior = this.connection
      .prepare("SELECT id FROM owned_story WHERE user_id=? AND link=? AND deleted_at IS NULL")
      .get(this.userId, link);
    if (prior) return String(prior.id);
    this.connection
      .prepare("DELETE FROM owned_story WHERE user_id=? AND link=? AND deleted_at IS NOT NULL")
      .run(this.userId, link);
  }
  insert(s: Story, link: string | null) {
    this.connection
      .prepare("INSERT INTO owned_story(user_id,id,link,saved_at,body) VALUES(?,?,?,?,?)")
      .run(this.userId, s.id, link, s.savedAt, JSON.stringify(s));
  }
  deleted(id: string, at: number | null) {
    this.connection
      .prepare("UPDATE owned_story SET deleted_at=? WHERE user_id=? AND id=?")
      .run(at, this.userId, id);
  }
  settings(value: Snapshot["limits"]) {
    this.connection
      .prepare("INSERT OR REPLACE INTO setting VALUES(?,'limits',?)")
      .run(this.userId, JSON.stringify(value));
  }
  transaction<T>(run: () => T) {
    this.connection.exec("BEGIN IMMEDIATE");
    try {
      const result = run();
      if (result instanceof Promise) throw Error("Asynchronous SQLite transaction");
      this.connection.exec("COMMIT");
      return result;
    } catch (e) {
      this.connection.exec("ROLLBACK");
      throw e;
    }
  }
  get(id: string) {
    const row = this.connection
      .prepare("SELECT body FROM owned_story WHERE user_id=? AND id=? AND deleted_at IS NULL")
      .get(this.userId, id);
    return row && storedStory.parse(JSON.parse(String(row.body)));
  }
  put(s: Story) {
    this.connection
      .prepare("UPDATE owned_story SET body=? WHERE user_id=? AND id=? AND deleted_at IS NULL")
      .run(JSON.stringify(storedStory.parse(s)), this.userId, s.id);
  }
  schedule(id: string, step?: Job["step"], at = this.clock(), attempts = 0) {
    if (!this.connection.prepare("SELECT 1 FROM owned_story WHERE user_id=? AND id=?").get(this.userId, id))
      throw Error("Missing story");
    if (!step) this.connection.prepare("DELETE FROM job WHERE story=?").run(id);
    else
      this.connection
        .prepare("INSERT OR REPLACE INTO job(story,step,run_at,attempts) VALUES(?,?,?,?)")
        .run(id, step, at, attempts);
  }
  jobs(): Task[] {
    return this.connection
      .prepare(
        "SELECT job.* FROM job JOIN owned_story s ON s.id=job.story WHERE s.user_id=? AND deleted_at IS NULL ORDER BY run_at",
      )
      .all(this.userId)
      .map((j) => ({
        id: String(j.story),
        step: jobStep.parse(j.step),
        runAt: Number(j.run_at),
        attempts: Number(j.attempts),
      }));
  }
  pending() {
    return this.connection
      .prepare(
        `SELECT story.id, json_extract(q.value,'$.id') AS question
   FROM owned_story story, json_each(story.body,'$.asked') q WHERE story.user_id=? AND deleted_at IS NULL
   AND json_extract(q.value,'$.askedAt') > coalesce(json_extract(q.value,'$.answeredAt'),0)
   AND coalesce(json_extract(q.value,'$.problem'),'')=''`,
      )
      .all(this.userId)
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
      this.connection
        .prepare("DELETE FROM request WHERE user_id=? AND at<=?")
        .run(this.userId, now - 7 * day);
      const fp = createHash("sha256").update(JSON.stringify(parts)).digest("hex");
      const prior = this.connection
        .prepare("SELECT fingerprint,result FROM request WHERE user_id=? AND id=?")
        .get(this.userId, key);
      if (prior) {
        if (prior.fingerprint !== fp)
          throw new Problem(409, "request_conflict", "Submission ID already used.");
        return JSON.parse(String(prior.result)) as T;
      }
      const result = apply();
      this.connection
        .prepare("INSERT INTO request(user_id,id,fingerprint,result,at) VALUES(?,?,?,?,?)")
        .run(this.userId, key, fp, JSON.stringify(result), now);
      return result;
    });
  }
  take(bucket: keyof Snapshot["calls"], amount = 1) {
    this.transaction(() => {
      const now = this.clock(),
        settings = limits(this.connection, this.userId);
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
        const row = this.connection
          .prepare("SELECT COUNT(*) AS n, MIN(at) AS oldest FROM call WHERE user_id=? AND bucket=? AND at>?")
          .get(this.userId, bucket, now - window)!;
        if (Number(row.n) + amount > max) throw new Limit(bucket, Number(row.oldest ?? now) + window);
      }
      const insert = this.connection.prepare("INSERT INTO call(user_id,bucket,at) VALUES (?,?,?)");
      for (let i = 0; i < amount; i++) insert.run(this.userId, bucket, now);
    });
  }
}

export class Store extends UserStore {
  get db() {
    return this.connection;
  }
  private release: () => void;
  constructor(file: string, clock = Date.now, owner?: string) {
    const release = exclusive(file);
    const existing = existsSync(file);
    try {
      const db = new DatabaseSync(file, { timeout: 5000 });
      try {
        chmodSync(file, 0o600);
        db.exec("PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL; PRAGMA foreign_keys=ON");
        initialize(db, existing, owner);
        super(file, clock, db, owner ? "primary" : "local");
        this.release = release;
      } catch (e) {
        db.close();
        throw e;
      }
    } catch (e) {
      release();
      throw e;
    }
  }
  close() {
    this.db.close();
    this.release();
  }
  purge() {
    const cutoff = this.clock() - 7 * day;
    this.transaction(() => {
      for (const sql of [
        "DELETE FROM owned_story WHERE deleted_at<?",
        "DELETE FROM call WHERE at<?",
        "DELETE FROM request WHERE at<=?",
      ])
        this.db.prepare(sql).run(cutoff);
    });
  }

  users() {
    return this.db.prepare("SELECT id,email,enabled FROM user ORDER BY created_at,id").all() as {
      id: string;
      email: string | null;
      enabled: number;
    }[];
  }
  forUser(id: string) {
    if (!this.db.prepare("SELECT 1 FROM user WHERE id=? AND enabled=1").get(id)) throw Error("Unknown user");
    return new UserStore(this.file, this.clock, this.db, id);
  }
  identify(email: string, subject: string) {
    return this.db
      .prepare(
        `UPDATE user SET google_sub=?,last_login_at=?
      WHERE email=? AND enabled=1 AND (google_sub IS NULL OR google_sub=?) RETURNING id`,
      )
      .get(subject, this.clock(), email.toLowerCase(), subject)?.id as string | undefined;
  }
  manage(action: string, email: string) {
    email = email.toLowerCase();
    if (this.userId !== "primary" || !gmail.test(email)) throw Error("Invalid user");
    if (action === "add") {
      this.db
        .prepare("INSERT INTO user(id,email,created_at) VALUES(?,?,?)")
        .run(randomUUID(), email, this.clock());
      return;
    }
    if (
      !["enable", "disable"].includes(action) ||
      !this.db
        .prepare("UPDATE user SET enabled=? WHERE email=? AND id<>'primary'")
        .run(Number(action === "enable"), email).changes
    )
      throw Error("Invalid operation");
  }
}
