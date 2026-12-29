import { spawn } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Ajv } from "ajv";
import tasks from "./tasks.json" with { type: "json" };
import type { Replies } from "./replies.js";
import { Limit, type UserStore } from "./store.js";
import { ProviderError } from "./worker.js";

export type Ask = <K extends keyof Replies>(
  task: K,
  input: string,
  signal: AbortSignal,
  language?: string,
) => Promise<Replies[K]>;
const ajv = new Ajv();
const disabled =
  "shell_tool unified_exec apps plugins browser_use browser_use_external computer_use in_app_browser image_generation view_image multi_agent hooks goals sleep_tool tool_suggest skill_mcp_dependency_install workspace_dependencies".split(
    " ",
  );
class Throttled extends ProviderError {}
const signedOut = "Codex is signed out. Sign in again on the server.";
// Only fixed messages may leave the CLI wrapper. Never print provider text, URLs or account details.
function failure(details: string): ProviderError {
  if (/not logged in|log in|\b401\b|unauthorized/i.test(details)) return new ProviderError(signedOut);
  if (/unknown.?issuer|certificate|tls handshake/i.test(details))
    return new ProviderError("Codex could not verify the TLS connection.");
  if (/usage[ _-]limit|rate[ _-]limit|\b429\b/i.test(details))
    return new Throttled("Codex reached the account usage limit.");
  if (/reconnect|network|connection|stream disconnected|error sending request/i.test(details))
    return new ProviderError("Codex could not connect to the service.");
  return new ProviderError("Codex did not finish.");
}

export function parseOutput<K extends keyof Replies>(
  task: K,
  raw: string,
  stderr = "",
  exitCode: number | null = 0,
): Replies[K] {
  let answer,
    finished = false,
    searched = false,
    failed = false,
    diagnostic = "";
  for (const line of raw.split("\n")) {
    if (!line.trim()) continue;
    let event;
    try {
      event = JSON.parse(line);
    } catch {
      continue;
    }
    if (event.type === "turn.failed" || event.type === "error") {
      // A transport error may precede a successful reconnect. A failed turn is final.
      diagnostic = String(event.error?.message ?? event.message ?? "").slice(0, 4096);
      failed ||= event.type === "turn.failed" || !/^Reconnecting\b/i.test(diagnostic);
    }
    if (event.type === "turn.completed") finished = true;
    if (!["item.started", "item.updated", "item.completed"].includes(event.type)) continue;
    const item = event.item;
    if (
      !item ||
      !(
        ["reasoning", "agent_message", "error"].includes(item.type) ||
        (task === "extend" &&
          (item.type === "web_search" || (item.type === "tool_call" && ["exec", "wait"].includes(item.tool))))
      )
    )
      throw new ProviderError("An unexpected tool was used. The reply was discarded.");
    if (event.type === "item.completed") {
      if (item.type === "web_search") searched = true;
      if (item.type === "agent_message") answer = item.text;
    }
  }
  if (exitCode !== 0 || failed || !finished || typeof answer !== "string")
    throw failure(diagnostic + "\n" + stderr);
  if (task === "extend" && !searched) throw new ProviderError("Codex did not confirm a web search.");
  let parsed: unknown;
  try {
    parsed = JSON.parse(answer);
  } catch {
    throw new ProviderError("The AI returned unreadable JSON.");
  }
  if (!ajv.validate(tasks[task].schema, parsed)) throw new ProviderError("The AI returned an invalid reply.");
  return parsed as Replies[K];
}

export class CodexQueue {
  private running = false;
  retryAt = 0;
  private urgent = new Set<() => void>();
  private ordinary = new Set<() => void>();

  async acquire(answer: boolean, signal: AbortSignal) {
    signal.throwIfAborted();
    if (!this.running) {
      this.running = true;
      return;
    }
    const pending = answer ? this.urgent : this.ordinary;
    await new Promise<void>((resolve, reject) => {
      const admit = () => {
        pending.delete(admit);
        signal.removeEventListener("abort", cancel);
        resolve();
      };
      const cancel = () => {
        pending.delete(admit);
        reject(signal.reason);
      };
      pending.add(admit);
      signal.addEventListener("abort", cancel, { once: true });
    });
  }
  release() {
    const next = this.urgent.values().next().value ?? this.ordinary.values().next().value;
    if (next) next();
    else this.running = false;
  }
  signedOut = false;
}

export class Codex {
  get signedOut() {
    return this.queue.signedOut;
  }
  private readonly queue: CodexQueue;
  constructor(
    private ledger: UserStore,
    private options: {
      command?: string;
      timeout?: number;
      queued?: (name: string) => void;
      queue?: CodexQueue;
    } = {},
  ) {
    this.queue = options.queue ?? new CodexQueue();
  }
  // One serial permit for every call using this login, including urgent questions.
  ask: Ask = async (task, input, signal, language = "en") => {
    await this.queue.acquire(task === "answer", signal);
    try {
      signal.throwIfAborted();
      if (this.queue.retryAt > this.ledger.clock()) throw new Limit("Codex", this.queue.retryAt);
      const spec = tasks[task],
        web = task === "extend";
      const dir = mkdtempSync(join(tmpdir(), "parallax-"));
      try {
        const schema = join(dir, "reply.json");
        writeFileSync(schema, JSON.stringify(spec.schema), { mode: 0o600 });
        const args = [
          "exec",
          "--ephemeral",
          "--ignore-user-config",
          "--ignore-rules",
          "--skip-git-repo-check",
          "--no-subagents",
          "--sandbox",
          "read-only",
          "--web-search",
          web ? "live" : "disabled",
          "-c",
          'approval_policy="never"',
          "-C",
          dir,
          "--model",
          spec.quick || web ? "gpt-6.2-sol" : "gpt-6.3-astra",
          "--effort",
          "low",
          "--output-schema",
          schema,
          "--json",
        ];
        for (const name of web ? disabled : [...disabled, "code_mode_host"]) args.push("--disable", name);
        const env = Object.fromEntries(
          Object.entries(process.env).filter(([key]) =>
            ["PATH", "HOME", "CODEX_HOME", "LANG", "TMPDIR", "SSL_CERT_FILE"].includes(key),
          ),
        );
        this.ledger.take("AI requests");
        this.options.queued?.(task);
        const child = spawn(this.options.command ?? "codex", [...args, "-"], {
          cwd: dir,
          env,
          detached: true,
        });
        let bytes = 0,
          out = "",
          err = "",
          aborted = false;
        const kill = () => {
          if (child.pid)
            try {
              process.kill(-child.pid, "SIGKILL");
            } catch {}
        };
        const abort = () => {
          aborted = true;
          kill();
        };
        const timer = setTimeout(abort, this.options.timeout ?? 240000);
        signal.addEventListener("abort", abort, { once: true });
        try {
          const code = await new Promise<number | null>((resolve, reject) => {
            child.on("error", () => reject(new ProviderError("The Codex CLI could not start.")));
            child.on("exit", kill);
            child.on("close", resolve);
            child.stdout.setEncoding("utf8").on("data", (chunk: string) => {
              bytes += Buffer.byteLength(chunk);
              if (bytes > 8 * 1024 * 1024) abort();
              else out += chunk;
            });
            child.stderr.setEncoding("utf8").on("data", (chunk: string) => {
              if (err.length < 65536) err += chunk;
            });
            child.stdin.on("error", () => {});
            child.stdin.end(spec.instructions.replaceAll("LANGUAGE", language) + "\n\n" + input);
          });
          signal.throwIfAborted();
          if (aborted) throw new ProviderError("Codex exceeded its time or output limit.");
          try {
            const result = parseOutput(task, out, err, code);
            this.queue.signedOut = false;
            return result;
          } catch (e) {
            if (e instanceof Throttled) {
              // Apply provider backoff to every queue using this login before releasing the slot.
              this.queue.retryAt = this.ledger.clock() + 3600000;
              throw new Limit("Codex", this.queue.retryAt);
            }
            if (e instanceof ProviderError && e.message === signedOut) this.queue.signedOut = true;
            throw e;
          }
        } finally {
          clearTimeout(timer);
          signal.removeEventListener("abort", abort);
        }
      } finally {
        rmSync(dir, { recursive: true, force: true });
      }
    } finally {
      this.queue.release();
    }
  };
}
