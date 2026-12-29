import { DatabaseSync } from "node:sqlite";
import {
  chmodSync,
  existsSync,
  linkSync,
  mkdtempSync,
  rmSync,
  openSync,
  fsyncSync,
  closeSync,
} from "node:fs";
import { dirname, join } from "node:path";
import { exclusive, validate } from "./store.js";

function sync(path: string) {
  const fd = openSync(path, "r");
  try {
    fsyncSync(fd);
  } finally {
    closeSync(fd);
  }
}
export function backup(file: string, target: string) {
  if (existsSync(target)) throw Error("Destination exists");
  const stage = mkdtempSync(join(dirname(target), ".desk-"));
  const copy = join(stage, "snapshot.db");
  try {
    const reader = new DatabaseSync(file, { readOnly: true, timeout: 5000 });
    try {
      reader.prepare("VACUUM INTO ?").run(copy);
    } finally {
      reader.close();
    }
    chmodSync(copy, 0o600);
    const test = new DatabaseSync(copy, { readOnly: true });
    try {
      validate(test);
      if (test.prepare("PRAGMA integrity_check").get()?.integrity_check !== "ok")
        throw Error("Snapshot failed integrity check");
    } finally {
      test.close();
    }
    sync(copy);
    linkSync(copy, target);
    sync(dirname(target));
  } finally {
    rmSync(stage, { recursive: true, force: true });
  }
}

export function restore(snapshot: string, file: string) {
  const release = exclusive(file);
  try {
    if (["", "-wal", "-shm", "-journal"].some((suffix) => existsSync(file + suffix)))
      throw Error("Restore requires an empty desk");
    backup(snapshot, file);
  } finally {
    release();
  }
}
