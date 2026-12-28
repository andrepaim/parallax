// Run on the VPS host. Only the installed helper can access the Docker volumes.
import { spawnSync } from "node:child_process";
import { parseArgs } from "node:util";
import { readSnapshot } from "../src/ledger.js";

type Action = "usage" | "preview-usage" | "check" | "status" | "ai" | "web";
type Run = (action: Action) => string;

function helper(action: Action) {
  const result = spawnSync("/usr/bin/sudo", ["-n", "/usr/local/sbin/parallax-phase0", action], {
    encoding: "utf8",
    timeout: 300000,
    stdio: ["ignore", "pipe", "pipe"],
  });
  // Never forward arbitrary provider diagnostics or credentials.
  if (result.status !== 0) throw new Error("Phase 0 " + action + " failed. No automatic retry.");
  // codex login status writes its success line to stderr on the pinned CLI.
  return action === "status" ? result.stdout + "\n" + result.stderr : result.stdout;
}

export function parseUsage(report: string): number {
  const counts = [...report.matchAll(/^AI requests minute\/hour\/day=(\d+)\/(\d+)\/(\d+)$/gm)];
  const minute = Number(counts[0]?.[1]),
    hour = Number(counts[0]?.[2]),
    day = Number(counts[0]?.[3]);
  if (counts.length !== 1 || !Number.isSafeInteger(day) || !(minute <= hour && hour <= day))
    throw new Error("Cannot reconcile the Phase 0 usage reports.");
  return day;
}

export function verify(run: Run, host: () => number, live: boolean, log: (message: string) => void) {
  function usage() {
    const worker = parseUsage(run("usage"));
    const local = host();
    const preview = parseUsage(run("preview-usage"));
    const total = worker + preview + local;
    if (!Number.isSafeInteger(total) || local < 0) throw new Error("Invalid usage.");
    log(`AI requests in 24h ${total} (worker ${worker}, preview ${preview}, host ${local}).`);
  }
  usage();
  if (!live) return;
  for (const action of ["ai", "web"] as const) {
    if (!run("check").includes("system CA bundle") || !run("status").includes("Logged in using ChatGPT"))
      throw new Error("Expected the signed-in TypeScript worker with system certificates.");
    const pass = action === "ai" ? "PASS structured answer" : "PASS Codex web search";
    try {
      if (!run(action).split("\n").includes(pass)) throw new Error("Unconfirmed " + action + " result.");
      log(pass);
    } finally {
      usage();
    }
  }
}

if (import.meta.main) {
  const { values } = parseArgs({
    options: { "host-db": { type: "string" }, run: { type: "boolean" } },
  });
  const path = values["host-db"];
  if (!path) throw new Error("Use --host-db FILE [--run].");
  const log = (message: string) => console.log(new Date().toISOString(), message);
  try {
    verify(
      helper,
      () => {
        try {
          return readSnapshot(path).calls["AI requests"].day;
        } catch {
          throw new Error("Cannot read the host diagnostics ledger.");
        }
      },
      !!values.run,
      log,
    );
  } catch (error) {
    log(error instanceof Error ? error.message : "Verification failed.");
    process.exitCode = 1;
  }
}
