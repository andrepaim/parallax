import { statSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";

const buckets = ["AI requests", "searches", "pages", "social"] as const;
type Bucket = typeof buckets[number];
type Counts = { minute: number; hour: number; day: number };
export type Snapshot = {
  limits: { searches: number; aiRequests: number };
  calls: Record<Bucket, Counts>;
};

const minute = 60_000;
const hour = 60 * minute;
const day = 24 * hour;

function validLimit(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= 0 && value <= 2000;
}

function limits(db: DatabaseSync): Snapshot["limits"] {
  const row = db.prepare("SELECT body FROM setting WHERE name='limits'").get();
  if (!row) return { searches: 200, aiRequests: 200 };
  if (typeof row.body === "string") {
    const value: unknown = JSON.parse(row.body);
    if (value && typeof value === "object" &&
        "searches" in value && validLimit(value.searches) &&
        "aiRequests" in value && validLimit(value.aiRequests)) {
      return { searches: value.searches, aiRequests: value.aiRequests };
    }
  }
  throw new Error("Invalid daily limits");
}

// Keep limits and counters in one short read transaction, including committed
// WAL entries. Closing the connection releases the snapshot even on failure.
export function readSnapshot(file: string, now = Date.now()): Snapshot {
  if (!statSync(file).isFile()) throw new Error("Missing desk ledger");
  const db = new DatabaseSync(file, { readOnly: true, timeout: 1000 });
  try {
    db.exec("BEGIN");
    const configured = limits(db);
    const totals = db.prepare(`
      SELECT count(*) FILTER (WHERE at > ?) AS minute,
             count(*) FILTER (WHERE at > ?) AS hour, count(*) AS day
        FROM call WHERE bucket = ? AND at > ?
    `);
    function count(bucket: Bucket): Counts {
      const row = totals.get(now - minute, now - hour, bucket, now - day);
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
  } finally {
    db.close();
  }
}

export function report({ limits, calls }: Snapshot): string {
  const lines = buckets.map(bucket => {
    const { minute, hour, day } = calls[bucket];
    return `${bucket} minute/hour/day=${minute}/${hour}/${day}`;
  });
  lines.push(`Daily limits: Settings(searches=${limits.searches}, aiRequests=${limits.aiRequests})`);
  return lines.join("\n");
}
