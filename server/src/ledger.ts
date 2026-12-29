import { readDesk } from "./database.js";
import type { DatabaseSync } from "node:sqlite";

const buckets = ["AI requests", "searches", "pages", "social"] as const;
type Bucket = (typeof buckets)[number];
type Counts = { minute: number; hour: number; day: number };
export type Snapshot = {
  limits: { searches: number };
  calls: Record<Bucket, Counts>;
};

const minute = 60_000;
const hour = 60 * minute;
const day = 24 * hour;

function validLimit(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= 0 && value <= 2000;
}

export function limits(db: DatabaseSync, userId: string | null): Snapshot["limits"] {
  const row =
    userId === null
      ? db.prepare("SELECT body FROM setting WHERE name='limits'").get()
      : db.prepare("SELECT body FROM setting WHERE user_id=? AND name='limits'").get(userId);
  if (!row) return { searches: 200 };
  if (typeof row.body === "string") {
    const value: unknown = JSON.parse(row.body);
    if (value && typeof value === "object" && "searches" in value && validLimit(value.searches)) {
      return { searches: value.searches };
    }
  }
  throw new Error("Invalid daily limits");
}

export function readSnapshot(file: string, now = Date.now(), userId = "local"): Snapshot {
  return readDesk(file, (db) => {
    const configured = limits(db, userId);
    const totals = db.prepare(`
      SELECT count(*) FILTER (WHERE at > ?) AS minute,
             count(*) FILTER (WHERE at > ?) AS hour, count(*) AS day
        FROM call WHERE user_id=? AND bucket = ? AND at > ?
    `);
    function count(bucket: Bucket): Counts {
      const row = totals.get(now - minute, now - hour, userId, bucket, now - day);
      if (typeof row?.minute !== "number" || typeof row.hour !== "number" || typeof row.day !== "number") {
        throw new Error("Invalid usage totals");
      }
      return { minute: row.minute, hour: row.hour, day: row.day };
    }
    return {
      limits: configured,
      calls: {
        "AI requests": count("AI requests"),
        searches: count("searches"),
        pages: count("pages"),
        social: count("social"),
      },
    };
  });
}

export function report({ limits, calls }: Snapshot): string {
  const lines = buckets.map((bucket) => {
    const { minute, hour, day } = calls[bucket];
    return `${bucket} minute/hour/day=${minute}/${hour}/${day}`;
  });
  lines.push(`Daily limits: Settings(searches=${limits.searches})`);
  return lines.join("\n");
}
