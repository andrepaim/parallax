import { X509Certificate } from "node:crypto";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { execFileSync } from "node:child_process";
import { strict as assert } from "node:assert";
import { access } from "./auth.js";
import { readSnapshot, report } from "./ledger.js";
import { articleUrl } from "./links.js";
import { Mutations } from "./mutations.js";
import { providers } from "./service.js";
import { Store } from "./store.js";

const signal = new AbortController().signal;
const sample = "NASA Artemis I launch November 2022";
export async function diagnostics(mode: string, file: string, config: string) {
  assert(["snapshot", "check", "search", "ai", "web"].includes(mode));
  // Attribute administrator probes to the primary reader on a hosted desk.
  const { google } = access(config);
  const usage = () => report(readSnapshot(file, Date.now(), google ? "primary" : "local"));
  if (mode === "snapshot") {
    console.log(usage());
    return;
  }
  const ledger = new Store(file, Date.now, google?.owner);
  const { ai, monid } = providers(ledger, config);
  try {
    console.log(usage());
    if (mode === "check") {
      assert(process.getuid?.() !== 0);
      const bundle = readFileSync(process.env.SSL_CERT_FILE || "/etc/ssl/certs/ca-certificates.crt", "utf8");
      const roots = bundle.match(/-----BEGIN CERTIFICATE-----[\s\S]+?-----END CERTIFICATE-----/g);
      assert(
        roots?.some((pem) => new X509Certificate(pem).ca),
        "Missing system trust roots",
      );
      execFileSync("codex", ["--version"], { stdio: "inherit" });
      execFileSync("codex-code-mode-host", ["--help"], { stdio: "ignore" });
      const test = join(dirname(file), "check", "desk.db");
      const store = new Store(test);
      try {
        new Mutations(store, () => {}).settings({ searches: 17 });
      } finally {
        store.close();
      }
      assert.equal(readSnapshot(test).limits.searches, 17);
      console.log("PASS non-root, SQLite write/reopen, system CA bundle and Codex executable");
      return;
    }
    if (mode === "search") {
      const result = await monid.run(
        "search",
        { query: sample, language: "en", location: "US", domain_type: "web" },
        signal,
      );
      assert(result.some((r) => articleUrl(String(r.url))));
      console.log("PASS Monid search");
      return;
    }
    if (mode === "ai") {
      const result = await ai.ask(
        "name",
        "<data>NASA launched Artemis I on 16 November 2022.</data>",
        signal,
      );
      assert(result.name && result.queries.length);
      console.log("PASS structured answer");
      return;
    }
    if (mode === "web") {
      assert((await ai.ask("extend", sample, signal)).pages.some((p) => articleUrl(p.url)));
      console.log("PASS Codex web search");
      return;
    }
  } finally {
    ledger.close();
    if (mode !== "check") console.log(usage());
  }
}
