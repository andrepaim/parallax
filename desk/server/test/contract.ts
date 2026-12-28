import { test } from "node:test";
import assert from "node:assert/strict";
import { once } from "node:events";
import { mkdtempSync, readFileSync, copyFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Store } from "../src/store.js";
import { serve } from "../src/service.js";

test("the versioned API matches the committed browser examples", async (t) => {
  t.mock.timers.enable({ apis: ["Date"], now: 1800000000000 });
  const dir = mkdtempSync(join(tmpdir(), "desk-contract-"));
  const file = join(dir, "desk.db");
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  copyFileSync("../build/read-contract/fixture.db", file);
  const db = new Store(file);
  try {
    db.db.exec("DELETE FROM story WHERE id!='quarry'; UPDATE story SET link='x:2063381'");
    const s = db.get("quarry")!;
    s.asked = [];
    db.put(s);
  } finally {
    db.close();
  }
  const service = serve(file, dir, 0, {
    async step() {
      return "DONE";
    },
    async answer() {},
  });
  t.after(() => service.close());
  await once(service.server, "listening");
  const addr = service.server.address();
  assert(addr && typeof addr === "object");
  const origin = "http://127.0.0.1:" + addr.port;
  async function check(name: string, path = name, body?: unknown, status = 200) {
    const response = await fetch(
      origin + "/api/v1/" + path,
      body
        ? {
            method: "POST",
            headers: { origin, "content-type": "application/json" },
            body: JSON.stringify(body),
          }
        : {},
    );
    assert.equal(response.status, status);
    const result = await response.json();
    const target = "../contract/" + name + ".json";
    if (process.env.UPDATE_DESK_CONTRACT === "1")
      writeFileSync(target, JSON.stringify(result, null, 2) + "\n");
    assert.deepEqual(result, JSON.parse(readFileSync(target, "utf8")));
  }
  for (const name of ["desk", "settings", "status"]) await check(name);
  await check("story", "story/quarry");
  await check("error", "story/missing", undefined, 404);
  await check("save", "save", { text: "https://x.com/tomasreyk/status/2063381" });
  await check("ask", "story/quarry/ask", { question: "What changed?" });
});
