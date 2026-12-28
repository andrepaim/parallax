// Run on the VPS host. Only the installed helper can access the Docker volumes.
import { spawnSync } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";
import { parseArgs } from "node:util";
import { readSnapshot } from "../src/ledger.js";

type Usage = { used: number; limit: number };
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

export function parseUsage(report: string): Usage {
  const counts = [...report.matchAll(/^AI requests minute\/hour\/day=(\d+)\/(\d+)\/(\d+)$/gm)];
  const limits = [...report.matchAll(/^Daily limits: Settings\(searches=\d+, aiRequests=(\d+)\)$/gm)];
  const minute = Number(counts[0]?.[1]),
    hour = Number(counts[0]?.[2]),
    used = Number(counts[0]?.[3]),
    limit = Number(limits[0]?.[1]);
  if (
    counts.length !== 1 ||
    limits.length !== 1 ||
    !Number.isSafeInteger(used) ||
    !(minute <= hour && hour <= used) ||
    !(limit <= 2000)
  )
    throw new Error("Cannot reconcile the Phase 0 usage reports.");
  return { used, limit };
}

export async function verify(
  run: Run,
  host: () => Usage,
  mode: "report" | "run" | "wait",
  reserve: number,
  pause: () => Promise<void>,
  log: (message: string) => void,
) {
  if (!Number.isSafeInteger(reserve) || reserve < 0) throw new Error("Invalid reserve.");
  function remaining() {
    const worker = parseUsage(run("usage"));
    const local = host();
    const preview = parseUsage(run("preview-usage"));
    const total = worker.used + preview.used + local.used;
    const limit = Math.min(worker.limit, preview.limit, local.limit);
    if (!Number.isSafeInteger(total) || !Number.isSafeInteger(limit)) throw new Error("Invalid usage.");
    log(
      "AI requests in 24h " +
        total +
        "/" +
        limit +
        " (worker " +
        worker.used +
        ", preview " +
        preview.used +
        ", host " +
        local.used +
        ").",
    );
    return limit - total;
  }
  if (mode === "report") {
    remaining();
    return;
  }
  const actions = ["ai", "web"] as const;
  for (const [index, action] of actions.entries()) {
    while (remaining() < actions.length - index + reserve) {
      log("Holding " + action + " to leave " + reserve + " calls for the desk.");
      if (mode !== "wait") throw new Error("Insufficient shared capacity.");
      await pause();
    }
    if (!run("check").includes("system CA bundle") || !run("status").includes("Logged in using ChatGPT"))
      throw new Error("Expected the signed-in TypeScript worker with system certificates.");
    const pass = action === "ai" ? "PASS structured answer" : "PASS Codex web search";
    try {
      if (!run(action).split("\n").includes(pass)) throw new Error("Unconfirmed " + action + " result.");
      log(pass);
    } catch (error) {
      remaining();
      throw error;
    }
  }
  remaining();
}

if (import.meta.main) {
  const { values } = parseArgs({
    options: {
      "host-db": { type: "string" },
      run: { type: "boolean" },
      wait: { type: "boolean" },
      reserve: { type: "string", default: "0" },
    },
  });
  const path = values["host-db"];
  if (!path || (values.run && values.wait))
    throw new Error("Use --host-db FILE [--run | --wait] [--reserve COUNT].");
  const deadline = Date.now() + 26 * 3600000;
  const log = (message: string) => console.log(new Date().toISOString(), message);
  try {
    await verify(
      helper,
      () => {
        try {
          const snapshot = readSnapshot(path);
          return { used: snapshot.calls["AI requests"].day, limit: snapshot.limits.aiRequests };
        } catch {
          throw new Error("Cannot read the host diagnostics ledger.");
        }
      },
      values.wait ? "wait" : values.run ? "run" : "report",
      Number(values.reserve),
      async () => {
        if (Date.now() + 1800000 > deadline) throw new Error("Timed out waiting for shared capacity.");
        await sleep(1800000);
      },
      log,
    );
  } catch (error) {
    log(error instanceof Error ? error.message : "Verification failed.");
    process.exitCode = 1;
  }
}
