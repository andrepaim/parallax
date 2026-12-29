import { statSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";

// One short read transaction includes committed WAL entries and releases the
// snapshot on close, including when a query or a decoder throws.
export function readDesk<T>(file: string, read: (db: DatabaseSync) => T): T {
  if (!statSync(file).isFile()) throw new Error("Missing desk database");
  const db = new DatabaseSync(file, { readOnly: true, timeout: 1000 });
  try {
    db.exec("BEGIN");
    return read(db);
  } finally {
    db.close();
  }
}
