import { join } from "node:path";
import { access } from "./auth.js";
import { Codex, CodexQueue } from "./codex.js";
import { Events } from "./events.js";
import { Monid, MonidAccount, keyFile } from "./monid.js";
import { Mutations } from "./mutations.js";
import { Pipeline } from "./pipeline.js";
import { Readers } from "./readers.js";
import { listen, type Desk } from "./server.js";
import { Store, type UserStore } from "./store.js";
import { Worker, type Processor } from "./worker.js";

export function providers(
  store: UserStore,
  config: string,
  queue = new CodexQueue(),
  account = new MonidAccount(),
) {
  const monid = new Monid(store, () => keyFile(join(config, "retrieval.env")), fetch, account);
  const ai = new Codex(store, undefined, undefined, undefined, queue);
  const readers = new Readers(monid);
  return { monid, ai, pipeline: new Pipeline(readers, ai.ask) };
}

export function serve(
  file: string,
  config: string,
  port: number,
  processor?: Processor,
  web?: string,
  security: ReturnType<typeof access> = access(config),
) {
  const store = new Store(file, Date.now, security.google?.owner);
  if (security.google) security.google.identify = (email, sub) => store.identify(email, sub);
  const desks = new Map<string, Desk>();
  const queue = new CodexQueue(),
    account = new MonidAccount();
  let worker: Worker;
  function register(scoped: UserStore) {
    const events = new Events();
    const { monid, ai, pipeline } = providers(scoped, config, queue, account);
    const changed = (id: string) => events.changed(id);
    if (worker) worker.add(scoped, processor ?? pipeline, changed);
    else worker = new Worker(scoped, processor ?? pipeline, changed);
    const busy = (id: string) => worker.busy(id);
    const actions = new Mutations(
      scoped,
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
      overdue: scoped.jobs().filter((j) => j.runAt < Date.now() - 60000 && !worker.busy(j.id)).length,
    });
    desks.set(scoped.userId, {
      events,
      actions,
      busy,
      status,
      search: () => monid.available,
    });
  }
  for (const user of store.users()) if (user.enabled) register(store.forUser(user.id));
  const server = listen(file, port, {
    ...security,
    desks,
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
      for (const desk of desks.values()) desk.events?.close();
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
