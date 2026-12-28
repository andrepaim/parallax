import { homedir } from "node:os";
import { join } from "node:path";
import { backup, restore } from "./backup.js";
import { diagnostics } from "./diagnostics.js";
import { Limit } from "./store.js";
import { ProviderError } from "./worker.js";
import { serve } from "./service.js";

process.umask(0o077);
const args = process.argv.slice(2);
const home = process.env.XDG_DATA_HOME?.trim() || join(homedir(), ".local", "share");
const file = join(home, "parallax", "desk.db");
const config = join(process.env.XDG_CONFIG_HOME?.trim() || join(homedir(), ".config"), "parallax");
const [mode, arg] = args;
try {
  if (mode === "phase0" && args.length >= 2) await diagnostics(args.slice(1), file, config);
  else if (mode === "probe" && args.length === 3) await diagnostics(args, file, config);
  else if (mode === "backup" && arg && args.length === 2) backup(file, arg);
  else if (mode === "restore" && arg && args.length === 2) restore(arg, file);
  else if (mode === "serve" && (args.length <= 2 || (args.length === 4 && args[2] === "--web"))) {
    const port = arg ?? "4748";
    if (!/^\d{4,5}$/.test(port) || Number(port) < 1024 || Number(port) > 65535) throw Error("Invalid port");
    const service = serve(file, config, Number(port), undefined, args[3]);
    for (const sig of ["SIGINT", "SIGTERM"] as const) process.once(sig, () => void service.close());
  } else {
    console.error(
      "Usage: parallax-desk serve [PORT] [--web DIRECTORY] | backup FILE | restore FILE | probe LINKS DIRECTORY | phase0 COMMAND",
    );
    process.exitCode = 2;
  }
} catch (error) {
  if ((mode === "phase0" || mode === "probe") && (error instanceof ProviderError || error instanceof Limit))
    console.error("Provider check failed. " + error.message);
  else
    console.error(
      mode === "serve"
        ? "Cannot start the desk. Check port, ownership, database and Google configuration."
        : "Desk command failed. Verify the arguments, data, account status and available capacity.",
    );
  process.exitCode = mode === "serve" ? 2 : 1;
}
