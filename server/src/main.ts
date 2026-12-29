import { readDesk } from "./database.js";
import { homedir } from "node:os";
import { join } from "node:path";
import { backup, restore } from "./backup.js";
import { diagnostics } from "./diagnostics.js";
import { access } from "./auth.js";
import { existsSync } from "node:fs";
import { Limit, Store } from "./store.js";
import { ProviderError } from "./worker.js";
import { serve } from "./service.js";

process.umask(0o077);
const args = process.argv.slice(2);
const home = process.env.XDG_DATA_HOME?.trim() || join(homedir(), ".local", "share");
const file = join(home, "parallax", "desk.db");
const config = join(process.env.XDG_CONFIG_HOME?.trim() || join(homedir(), ".config"), "parallax");
const [mode, arg] = args;
try {
  if (mode === "diagnose" && arg && args.length === 2) await diagnostics(arg, file, config);
  else if (
    mode === "users" &&
    ((arg === "list" && args.length === 2) ||
      (["add", "enable", "disable"].includes(arg ?? "") && args.length === 3))
  ) {
    const { google } = access(config);
    if (!google || !existsSync(file)) throw Error("Hosted desk required");
    if (readDesk(file, (db) => db.prepare("PRAGMA user_version").get()?.user_version) !== 1)
      throw Error("Start the hosted server before managing users");
    const store = new Store(file, Date.now, google.owner);
    try {
      if (arg === "list")
        for (const u of store.users()) console.log(u.email, u.enabled ? "enabled" : "disabled");
      else store.manage(arg!, args[2]!);
    } finally {
      store.close();
    }
  } else if (mode === "backup" && arg && args.length === 2) backup(file, arg);
  else if (mode === "restore" && arg && args.length === 2) restore(arg, file);
  else if (mode === "serve" && (args.length <= 2 || (args.length === 4 && args[2] === "--web"))) {
    const port = arg ?? "4747";
    if (!/^\d{4,5}$/.test(port) || Number(port) < 1024 || Number(port) > 65535) throw Error("Invalid port");
    const service = serve(file, config, Number(port), undefined, args[3]);
    for (const sig of ["SIGINT", "SIGTERM"] as const) process.once(sig, () => void service.close());
  } else {
    console.error(
      "Usage: parallax-desk serve [PORT] [--web DIRECTORY] | users list | users add|enable|disable EMAIL | backup FILE | restore FILE | diagnose snapshot|check|search|ai|web",
    );
    process.exitCode = 2;
  }
} catch (error) {
  if (mode === "diagnose" && (error instanceof ProviderError || error instanceof Limit))
    console.error("Provider check failed. " + error.message);
  else
    console.error(
      mode === "serve"
        ? "Cannot start the desk. Check port, ownership, database and Google configuration."
        : "Desk command failed. Verify the arguments, data, account status and available capacity.",
    );
  process.exitCode = mode === "serve" ? 2 : 1;
}
