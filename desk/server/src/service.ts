import { join } from "node:path";
import { access } from "./auth.js";
import { Codex } from "./codex.js";
import { Events } from "./events.js";
import { Monid, keyFile } from "./monid.js";
import { Mutations } from "./mutations.js";
import { Pipeline } from "./pipeline.js";
import { Readers } from "./readers.js";
import { listen } from "./server.js";
import { Store } from "./store.js";
import { Worker, type Processor } from "./worker.js";

export function providers(store: Store, config: string, measure = false) {
  const monid = new Monid(store, () => keyFile(join(config, "retrieval.env")));
  const ai = new Codex(store, "codex", 240000, (task, ms) => {
    if (measure) console.log("CLI task=" + task + " queue_ms=" + ms);
  });
  const readers = new Readers(monid);
  return { monid, ai, readers, pipeline: new Pipeline(readers, ai.ask) };
}

export function serve(file: string, config: string, port: number, processor?: Processor, web?: string) {
  const security = access(config);
  const store = new Store(file);
  const events = new Events();
  const { monid, ai, pipeline } = providers(store, config);
  const worker = new Worker(store, processor ?? pipeline, (id) => events.changed(id));
  const busy = (id: string) => worker.busy(id);
  const actions = new Mutations(
    store,
    (id, cancel) => {
      if (cancel !== undefined) worker.cancel(id, cancel === "story" ? undefined : cancel);
      events.changed(id);
      worker.wake();
    },
    busy,
  );
  const status = () => ({
    version: "typescript-1",
    codex: ai.signedOut ? "signed_out" : "unknown",
    monid: monid.stopped ? "refused" : monid.available ? "configured" : "missing",
    overdue: store.jobs().filter((j) => j.runAt < Date.now() - 60000 && !worker.busy(j.id)).length,
  });
  const server = listen(file, port, {
    ...security,
    events,
    actions,
    busy,
    status,
    search: () => monid.available,
    ...(web ? { web } : {}),
  });
  server.once("listening", () => {
    store.purge();
    worker.start();
    console.log("Parallax is running on port " + port);
  });
  let closing: Promise<void> | undefined;
  const close = () =>
    (closing ??= (async () => {
      events.close();
      const stopped = new Promise<void>((resolve) => server.close(() => resolve()));
      const timer = setTimeout(() => server.closeAllConnections(), 3000);
      try {
        await stopped;
        await worker.stop();
      } finally {
        clearTimeout(timer);
        store.close();
      }
    })());
  server.on("error", () => {
    process.exitCode = 1;
    console.error("Could not start the desk.");
    void close();
  });
  return { server, close };
}
