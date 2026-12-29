import { mkdtempSync, rmSync } from "node:fs";
import { join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { setTimeout as pause } from "node:timers/promises";
import { serve } from "../src/service.js";
import { Google, callback } from "../src/auth.js";
import { Store } from "../src/store.js";
import { type Processor } from "../src/worker.js";
import { Pipeline } from "../src/pipeline.js";
import type { Ask } from "../src/codex.js";

import { populate } from "./fixtures.js";
const directory = mkdtempSync(join(tmpdir(), "parallax-demo-"));
const file = join(directory, "desk.db");
populate(file, true, process.env.DEMO_API_ONLY ? "demo@gmail.com" : undefined);
const processor: Processor = {
  async step(_, s, signal) {
    if (s.seed.title.startsWith("Restart test")) await pause(8000, undefined, { signal });
    return "DONE";
  },
  async answer(story, question, signal, publish) {
    await pause(600, undefined, { signal });
    const fake = (async (_task, input) =>
      input.startsWith("Web supplement")
        ? { points: [{ text: "It rained that day.", refs: [story.nextId + ".0"] }], missing: "", query: "" }
        : question.text.includes("weather")
          ? { points: [], missing: "the weather on the day", query: "Quarry weather archive" }
          : {
              points: [
                {
                  text: "Contributors asked Quarry Labs to reverse the decision.",
                  refs: ["2.1", "2.2"],
                },
                {
                  text: "Some commenters say sellers should pay.",
                  refs: ["c1"],
                },
                { text: "Made up.", refs: ["9.9"] },
              ],
              missing: "",
              query: "",
            }) as Ask;
    const pipeline = new Pipeline(
      {
        async open() {},
        async discuss() {},
        async search() {
          await pause(600, undefined, { signal });
          return [{ url: "https://weather.example/archive", title: "Daily report", date: "" }];
        },
        async page(url) {
          return {
            url,
            title: "Daily report",
            publisher: "weather.example",
            published: "2026-01-01",
            sentences: ["The station recorded rain throughout the afternoon."],
          };
        },
      },
      fake,
    );
    await pipeline.answer(story, question, signal, publish);
  },
};
// This file is mounted only into the disposable CI container. Fake the Google
// exchange while exercising the actual cookies, redirects, sessions and events.
function hosted() {
  const origin = "https://127.0.0.1:4843";
  const owner = "demo@gmail.com";
  const google = new Google(origin, owner, "fixture", async (code) => ({
    nonce: code.replace(/^second\./, ""),
    email: code.startsWith("second.") ? "second@gmail.com" : owner,
    email_verified: true,
    sub: code.startsWith("second.") ? "2" : "1",
  }));
  const begin = google.begin.bind(google);
  google.begin = () => {
    const attempt = begin();
    const nonce = new URL(attempt.location).searchParams.get("nonce");
    return { ...attempt, location: callback + "?state=" + attempt.state + "&code=" + nonce };
  };
  const store = new Store(file, Date.now, owner);
  store.manage("add", "second@gmail.com");
  store.close();
  return serve(file, directory, 4747, processor, undefined, { bind: "0.0.0.0", google });
}
const service = process.env.DEMO_API_ONLY
  ? hosted()
  : serve(file, directory, Number(process.argv[2]), processor, resolve("../web"));
for (const sig of ["SIGTERM", "SIGINT"] as const)
  process.once(sig, async () => {
    await service.close();
    rmSync(directory, { recursive: true, force: true });
  });
