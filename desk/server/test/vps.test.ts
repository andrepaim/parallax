import assert from "node:assert/strict";
import { test } from "node:test";
import { parseUsage, verify } from "./vps.js";
import { report } from "../src/ledger.js";

const empty = { minute: 0, hour: 0, day: 0 };
function usage(day: number) {
  return report({
    calls: {
      "AI requests": { ...empty, day },
      searches: empty,
      pages: empty,
      social: empty,
    },
    limits: { searches: 200 },
  });
}

test("reject missing or mixed snapshots and retain usage reporting across versions", () => {
  for (const invalid of ["", usage(1) + "\n" + usage(2), usage(1).replace("0/0/1", "2/3/1")])
    assert.throws(() => parseUsage(invalid));
  const log: string[] = [];
  const run = (op: string) => {
    if (op === "usage") return usage(138);
    if (op === "preview-usage") return usage(62).replace("searches=200)", "searches=200, aiRequests=200)");
    throw new Error("Unexpected call");
  };
  verify(
    run,
    () => 4,
    false,
    (line) => log.push(line),
  );
  assert.match(log[0]!, /204 \(worker 138, preview 62, host 4\)/);
  assert.throws(
    () =>
      verify(
        run,
        () => {
          throw new Error("Missing ledger");
        },
        true,
        () => {},
      ),
    /Missing ledger/,
  );
});

test("counts over 200 never gate live checks, and attempts are still reported", () => {
  const calls: string[] = [];
  const log: string[] = [];
  const run = (op: string) => {
    if (op === "usage") return usage(205 + calls.length);
    if (op === "preview-usage") return usage(62);
    if (op === "check") return "system CA bundle";
    if (op === "status") return "Logged in using ChatGPT";
    calls.push(op);
    return op === "ai" ? "PASS structured answer" : "PASS Codex web search";
  };
  verify(
    run,
    () => 4,
    true,
    (line) => log.push(line),
  );
  assert.deepEqual(calls, ["ai", "web"]);
  assert.match(log.at(-1)!, /273 \(worker 207/);
});

test("reject a stale image or failed answer without starting another request", () => {
  for (const ready of [false, true]) {
    const calls: string[] = [];
    const run = (op: string) => {
      if (op === "usage" || op === "preview-usage") return usage(0);
      if (op === "check") return ready ? "system CA bundle" : "Kotlin";
      if (op === "status") return "Logged in using ChatGPT";
      calls.push(op);
      return "failure";
    };
    assert.throws(() =>
      verify(
        run,
        () => 0,
        true,
        () => {},
      ),
    );
    assert.deepEqual(calls, ready ? ["ai"] : []);
  }
});
