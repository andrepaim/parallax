import { X509Certificate } from "node:crypto";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { execFileSync } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";
import { strict as assert } from "node:assert";
import { readSnapshot, report } from "./ledger.js";
import { articleUrl, link } from "./links.js";
import { storedStory } from "./model.js";
import { Mutations } from "./mutations.js";
import { providers } from "./service.js";
import { Store } from "./store.js";
import { project } from "./view.js";
import { Worker } from "./worker.js";

const signal = new AbortController().signal;
const sample = "NASA Artemis I launch November 2022";
function links(file: string) {
  return readFileSync(file, "utf8")
    .split(/\r?\n/)
    .map((s) => s.trim())
    .filter((s) => s && !s.startsWith("#"))
    .map(link);
}

export async function diagnostics(command: string[], file: string, config: string) {
  const [mode, arg, name] = command;
  if (mode === "snapshot") {
    console.log(report(readSnapshot(file)));
    return;
  }
  const ledger = new Store(file);
  const { ai, readers, monid, pipeline } = providers(ledger, config, true);
  try {
    console.log(report(readSnapshot(file)));
    if (mode === "usage") return;
    if (mode === "check") {
      assert(process.env.PARALLAX_CODEX_SERIAL === "1" && process.getuid?.() !== 0);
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
        new Mutations(store, () => {}).settings({ searches: 17, aiRequests: 23 });
      } finally {
        store.close();
      }
      assert.equal(readSnapshot(test).limits.aiRequests, 23);
      console.log("PASS non-root, SQLite write/reopen, system CA bundle, Codex executable and serial mode");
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
    if (!arg) throw Error("Missing input");
    const items = links(arg);
    if (mode === "read") {
      assert(
        items.length === 10 &&
          new Set(items.map((i) => i.key)).size === 10 &&
          items.every((i) => i.site === "ARTICLE"),
      );
      const { direct, extract } = await import("./readers.js");
      for (const [i, item] of items.entries()) {
        const start = Date.now();
        const ok = await direct(item.url, signal)
          .then(({ url, html }) => !!extract(url, html))
          .catch(() => false);
        console.log(
          "article=" +
            (i + 1) +
            " result=" +
            (ok ? "opened" : "unavailable") +
            " elapsed_ms=" +
            (Date.now() - start),
        );
      }
      return;
    }
    assert(name && items.length && monid.available);
    if (mode === "probe") mkdirSync(name, { mode: 0o700 });
    else
      assert(
        mode === "load" &&
          /^[\w-]{1,48}$/.test(name) &&
          new Set(items.slice(0, 4).map((i) => i.key)).size === 4,
      );
    const store = new Store(
      mode === "probe" ? join(name, "probe.db") : join(dirname(file), "load-" + name, "desk.db"),
    );
    const times = new Map<string, number>();
    const worker = new Worker(store, pipeline, (id) => {
      if (mode !== "probe" || times.has(id)) return;
      const s = store.get(id);
      if (s && project(s).view(undefined, 0).events.length >= 3) times.set(id, Date.now() - s.savedAt);
    });
    const api = new Mutations(store, () => worker.wake());
    try {
      if (mode === "probe") {
        for (const [i, l] of items.entries()) {
          const start = Date.now();
          const id = api.save({ text: l.url }).saved[0]!.id;
          api.change(id, "follow", { on: false });
          worker.start();
          while (Date.now() - start < 420000) {
            const s = store.get(id)!;
            if (s.builtAt || s.needsText || s.retryAt > Date.now() + 60000) break;
            await sleep(200);
          }
          await worker.stop();
          store.schedule(id);
          const s = store.get(id)!;
          writeFileSync(
            join(name, String(i + 1).padStart(2, "0") + ".json"),
            JSON.stringify(project(s).view(undefined, 0)),
            { mode: 0o600 },
          );
          const pages = s.sources.filter((p) => p.origin !== "SAVED");
          console.log(
            "item=" +
              (i + 1) +
              " opened=" +
              !!s.seed.sentences.length +
              " timeline_ms=" +
              (times.get(id) ?? "-") +
              " done_ms=" +
              (s.builtAt ? s.builtAt - start : "-") +
              " read=" +
              pages.filter((p) => !["FAILED", "LIMITED", "WAITING"].includes(p.state)).length +
              "/" +
              pages.length,
          );
        }
      } else {
        const start = Date.now();
        store.transaction(() => {
          for (const [i, l] of items.slice(0, 4).entries()) {
            const id = "load" + i;
            const prior = store.get(id);
            if (prior) {
              assert(
                link(prior.seed.url).key === l.key ||
                  store.db.prepare("SELECT link FROM story WHERE id=?").get(id)?.link === l.key,
              );
              continue;
            }
            const s = storedStory.parse({
              id,
              seed: { site: l.site, url: l.url },
              savedAt: start,
              following: false,
            });
            store.db
              .prepare("INSERT INTO story(id,link,saved_at,body) VALUES(?,?,?,?)")
              .run(id, l.key, start, JSON.stringify(s));
            store.schedule(id, "OPEN");
          }
          if (!store.get("questions")) {
            const s = storedStory.parse({
              id: "questions",
              savedAt: start,
              builtAt: start,
              following: false,
              nextId: 4,
              sources: [
                {
                  id: 1,
                  state: "READ",
                  title: "Transit vote",
                  url: "https://example.com/transit",
                  sentences: ["The council approved a tram on Monday.", "The line will open in May."],
                },
              ],
              asked: ["What did the council approve?", "When will it open?"].map((text, i) => ({
                id: i + 2,
                text,
                askedAt: start,
              })),
            });
            store.db
              .prepare("INSERT INTO story(id,saved_at,body) VALUES(?,?,?)")
              .run(s.id, start, JSON.stringify(s));
          }
        });
        const finished = new Set<string>();
        const done = (key: string) => {
          if (!finished.has(key)) console.log("finished=" + key + " elapsed_ms=" + (Date.now() - start));
          finished.add(key);
        };
        worker.start();
        while (finished.size < 6) {
          assert(Date.now() - start < 1800000);
          for (let i = 0; i < 4; i++) {
            const id = "load" + i,
              s = store.get(id)!;
            assert(!s.problem && !s.needsText);
            if (s.builtAt && !store.jobs().some((j) => j.id === id)) done(id);
          }
          const q = store.get("questions")!.asked;
          assert.equal(q.length, 2);
          for (const item of q) {
            assert(!item.problem);
            if (item.answeredAt) {
              assert(item.points.length);
              done("question-" + item.id);
            }
          }
          await sleep(200);
        }
        assert.equal(store.db.prepare("SELECT COUNT(*) n FROM story").get()?.n, 5);
        console.log("PASS four stories and two urgent questions");
      }
    } finally {
      await worker.stop();
      store.close();
    }
  } finally {
    ledger.close();
    if (!["usage", "check", "read"].includes(mode ?? "")) console.log(report(readSnapshot(file)));
  }
}
