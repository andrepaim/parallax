import { copyFileSync, mkdtempSync, rmSync } from "node:fs";
import { join, resolve } from "node:path";
import { tmpdir } from "node:os";
import { setTimeout as pause } from "node:timers/promises";
import { serve } from "../src/service.js";
import { answer } from "../src/analysis.js";
import type { Ask } from "../src/codex.js";

// Share the reference browser fixture, never its writer or any real provider.
const directory = mkdtempSync(join(tmpdir(), "parallax-demo-"));
const file = join(directory, "desk.db");
copyFileSync("../build/read-contract/demo.db", file);
const service = serve(
  file,
  directory,
  Number(process.argv[2]),
  {
    async step() {
      return "DONE";
    },
    async answer(story, question, signal) {
      await pause(600, undefined, { signal });
      const fake = (async () =>
        question.text.includes("weather")
          ? { points: [], missing: "the weather on the day" }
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
            }) as Ask;
      await answer(story, question, fake, signal);
    },
  },
  process.env.DEMO_API_ONLY ? undefined : resolve("../web"),
);
for (const sig of ["SIGTERM", "SIGINT"] as const)
  process.once(sig, async () => {
    await service.close();
    rmSync(directory, { recursive: true, force: true });
  });
