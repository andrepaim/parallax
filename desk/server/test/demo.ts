import { copyFileSync, mkdtempSync, rmSync } from "node:fs";
import { join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { setTimeout as pause } from "node:timers/promises";
import { serve } from "../src/service.js";
import { listen } from "../src/server.js";
import { Google, callback } from "../src/auth.js";
import { Store } from "../src/store.js";
import { Worker, type Processor } from "../src/worker.js";
import { Events } from "../src/events.js";
import { Mutations } from "../src/mutations.js";
import { Pipeline } from "../src/pipeline.js";
import type { Ask } from "../src/codex.js";

// Share the reference browser fixture, never its writer or any real provider.
const directory = mkdtempSync(join(tmpdir(), "parallax-demo-"));
const file = join(directory, "desk.db");
copyFileSync("../build/read-contract/demo.db", file);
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
  const google = new Google(origin, owner, "fixture", async (nonce) => ({
    nonce,
    email: owner,
    email_verified: true,
    sub: "1",
  }));
  const begin = google.begin.bind(google);
  google.begin = () => {
    const attempt = begin();
    const nonce = new URL(attempt.location).searchParams.get("nonce");
    return { ...attempt, location: callback + "?state=" + attempt.state + "&code=" + nonce };
  };
  const store = new Store(file),
    events = new Events();
  const worker = new Worker(store, processor, (id) => events.changed(id));
  const actions = new Mutations(
    store,
    (id, cancel) => {
      if (cancel !== undefined) worker.cancel(id, cancel === "story" ? undefined : cancel);
      events.changed(id);
      worker.wake();
    },
    (id) => worker.busy(id),
  );
  const server = listen(file, 4747, {
    bind: "0.0.0.0",
    google,
    events,
    actions,
    busy: (id) => worker.busy(id),
    status: () => ({ version: "test", codex: "signed_out", monid: "refused", overdue: 0 }),
  });
  worker.start();
  return {
    async close() {
      events.close();
      server.close();
      await worker.stop();
      store.close();
    },
  };
}
const service = process.env.DEMO_API_ONLY
  ? hosted()
  : serve(file, directory, Number(process.argv[2]), processor, resolve("../web"));
for (const sig of ["SIGTERM", "SIGINT"] as const)
  process.once(sig, async () => {
    await service.close();
    rmSync(directory, { recursive: true, force: true });
  });
