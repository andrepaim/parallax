// Run inside the server image with a read-only snapshot and a read-only restored database.
// Report counts only. Never print a differing row, which could contain private text.
import { DatabaseSync } from "node:sqlite";
import { isDeepStrictEqual } from "node:util";

function compare(snapshot, restored) {
  const counts = {};
  const tables = (db) =>
    db
      .prepare("SELECT name FROM sqlite_schema WHERE type='table' AND name NOT GLOB 'sqlite_*' ORDER BY name")
      .all()
      .map((row) => row.name);
  const names = tables(snapshot);
  const version = db => db.prepare("PRAGMA user_version").get().user_version;
  const v = version(snapshot);
  if (v !== version(restored) || ![0, 1].includes(v)) throw Error("Unexpected version");
  const order = v === 1
    ? { user: "id", owned_story: "id", job: "story", setting: "user_id, name", call: "user_id, bucket, at", request: "user_id, id" }
    : { story: "id", job: "story", setting: "name", call: "bucket, at", request: "id" };
  if (
    !isDeepStrictEqual(names, tables(restored)) ||
    !(v === 1 ? Object.keys(order) : ["story", "job", "setting", "call"]).every((name) => names.includes(name))
  )
    throw Error("Unexpected tables");

  // VACUUM can renumber rowids. Compare actual columns, including repeated identical calls.
  for (const name of names) {
    if (!Object.hasOwn(order, name)) throw Error("Unknown table");
    const sql = 'SELECT * FROM "' + name + '" ORDER BY ' + order[name];
    const other = restored.prepare(sql).iterate();
    counts[name] = 0;
    for (const row of snapshot.prepare(sql).iterate()) {
      if (!isDeepStrictEqual(row, other.next().value)) throw Error("Row mismatch");
      counts[name]++;
    }
    if (!other.next().done) throw Error("Unexpected extra row");
  }
  const { sources, questions } = restored
    .prepare(
      `
    SELECT coalesce(sum(json_array_length(body, '$.sources')), 0) AS sources,
           coalesce(sum(json_array_length(body, '$.asked')), 0) AS questions FROM ${v === 1 ? "owned_story" : "story"}
  `,
    )
    .get();
  console.log("PASS restored rows match snapshot", { ...counts, sources, questions });
}

const open = (file) => new DatabaseSync(file, { readOnly: true });
try {
  const snapshot = open(process.argv[2]);
  try {
    const restored = open(process.argv[3]);
    try {
      compare(snapshot, restored);
    } finally {
      restored.close();
    }
  } finally {
    snapshot.close();
  }
} catch {
  console.error("Restore verification failed. Check the snapshot and restored database privately.");
  process.exitCode = 1;
}
