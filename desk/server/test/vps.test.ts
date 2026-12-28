import assert from "node:assert/strict";
import { test } from "node:test";
import { parseUsage, verify } from "./vps.js";
import { report } from "../src/ledger.js";

const empty = { minute: 0, hour: 0, day: 0 };
function usage(day: number) {
  return report({
    calls: { "AI requests": { ...empty, day }, searches: empty, pages: empty, social: empty },
    limits: { searches: 200, aiRequests: 200 },
  });
}
test("combine independent rolling ledgers and reject missing or mixed snapshots", async () => {
  assert.deepEqual(parseUsage(usage(138)), { used: 138, limit: 200 });
  for (const invalid of ["", usage(1) + "\n" + usage(2), usage(1).replace("0/0/1", "2/3/1")])
    assert.throws(() => parseUsage(invalid));
  const log: string[] = [];
  const run = (op: string) => {
    if (op === "usage") return usage(138);
    if (op === "preview-usage") return usage(62);
    throw new Error("Unexpected call");
  };
  const host = () => ({ used: 4, limit: 200 });
  await verify(
    run,
    host,
    "report",
    0,
    async () => {},
    (line) => log.push(line),
  );
  assert.match(log[0]!, /204\/200/);
  await assert.rejects(
    verify(
      run,
      host,
      "run",
      0,
      async () => {},
      () => {},
    ),
    /Insufficient/,
  );
  await assert.rejects(
    verify(
      run,
      () => {
        throw new Error("Missing ledger");
      },
      "run",
      0,
      async () => {},
      () => {},
    ),
    /Missing ledger/,
  );
});
test("wait for the reserve, recount before web, and never repeat the first check", async () => {
  let preview = 62,
    worker = 138,
    waits = 0;
  const calls: string[] = [];
  const run = (op: string) => {
    if (op === "usage") return usage(worker);
    if (op === "preview-usage") return usage(preview);
    if (op === "check") return "system CA bundle";
    if (op === "status") return "Logged in using ChatGPT";
    calls.push(op);
    worker++;
    preview++;
    return op === "ai" ? "PASS structured answer" : "PASS Codex web search";
  };
  await verify(
    run,
    () => ({ used: 4, limit: 200 }),
    "wait",
    11,
    async () => {
      assert(++waits <= 2);
      preview = waits === 1 ? 45 : 35;
    },
    () => {},
  );
  assert.equal(waits, 2);
  assert.deepEqual(calls, ["ai", "web"]);
});
test("reject a stale image or failed answer without starting another request", async () => {
  for (const ready of [false, true]) {
    const calls: string[] = [];
    const run = (op: string) => {
      if (op === "usage" || op === "preview-usage") return usage(0);
      if (op === "check") return ready ? "system CA bundle" : "Kotlin";
      if (op === "status") return "Logged in using ChatGPT";
      calls.push(op);
      return "failure";
    };
    await assert.rejects(
      verify(
        run,
        () => ({ used: 0, limit: 200 }),
        "wait",
        0,
        async () => {
          assert.fail();
        },
        () => {},
      ),
    );
    assert.deepEqual(calls, ready ? ["ai"] : []);
  }
});
