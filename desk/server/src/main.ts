import { homedir } from "node:os";
import { join } from "node:path";
import { readSnapshot, report } from "./ledger.js";
import { access } from "./auth.js";
import { listen } from "./server.js";

function fail(message: string, code = 1) {
  console.error(message);
  process.exitCode = code;
}

const args = process.argv.slice(2);
const { XDG_DATA_HOME, XDG_CONFIG_HOME } = process.env;
const home = XDG_DATA_HOME?.trim() ? XDG_DATA_HOME : join(homedir(), ".local", "share");
const file = join(home, "parallax", "desk.db");

if (args.length === 2 && args[0] === "phase0" && args[1] === "snapshot") {
  try {
    console.log(report(readSnapshot(file)));
  } catch {
    fail("Cannot read the existing desk ledger.");
  }
} else if (args[0] === "serve" && args.length <= 2) {
  const port = args[1] ?? "4748";
  if (!/^\d{4,5}$/.test(port) || Number(port) < 1024 || Number(port) > 65535) {
    fail("Choose a port from 1024 to 65535.", 2);
  } else
    try {
      const options = access(join(XDG_CONFIG_HOME || join(homedir(), ".config"), "parallax"));
      listen(file, Number(port), options)
        .on("error", () => fail("Cannot start the server."))
        .once("listening", () => console.log("Read-only Parallax API listening on port " + port));
    } catch {
      fail("Check the bind address, origin and Google configuration.", 2);
    }
} else {
  fail("Usage: node dist/src/main.js phase0 snapshot | serve [PORT]", 2);
}
