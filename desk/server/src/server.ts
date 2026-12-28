import { assets } from "./static.js";
import { createServer, type IncomingMessage, type ServerResponse } from "node:http";
import { callback, cookieName, lifetime, login, stateCookie, type Google } from "./auth.js";
import type { Mutations } from "./mutations.js";
import { Events } from "./events.js";
import { body, cookie, Problem } from "./http.js";
import { readSnapshot } from "./ledger.js";
import { desk, story } from "./stories.js";

function json(response: ServerResponse, status: number, value: unknown) {
  response.writeHead(status, { "Content-Type": "application/json; charset=utf-8" });
  response.end(JSON.stringify(value));
}
function redirect(res: ServerResponse, location: string) {
  res.writeHead(303, { Location: location });
  res.end();
}
function session(value: string) {
  return (
    cookieName +
    "=" +
    value +
    "; Path=/; Max-Age=" +
    (value ? lifetime : 0) +
    "; HttpOnly; Secure; SameSite=Strict"
  );
}

type Options = {
  web?: string;
  actions?: Mutations;
  search?: () => boolean;
  status?: () => unknown;
  busy?: (id: string) => boolean;
  bind?: string;
  google?: Google;
  events?: Events;
  clock?: () => number;
};
export function listen(file: string, port: number, options: Options = {}) {
  const { bind = "127.0.0.1", google, events = new Events(), clock = Date.now } = options;
  if (bind !== "127.0.0.1" && !google) throw Error("Hosted mode requires sign-in");

  const send = options.web ? assets(options.web) : undefined;
  async function handle(req: IncomingMessage, res: ServerResponse) {
    res.setHeader("Cache-Control", "no-store");
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Referrer-Policy", "no-referrer");
    res.setHeader("Cross-Origin-Resource-Policy", "same-origin");
    res.setHeader("X-Frame-Options", "DENY");
    res.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
    const headers = req.headersDistinct;
    const host = headers.host?.[0]?.toLowerCase();
    const expected = google
      ? [new URL(google.origin).host]
      : ["127.0.0.1:" + req.socket.localPort, "localhost:" + req.socket.localPort];
    const origin = google?.origin ?? "http://" + host;
    if (
      !host ||
      headers.host?.length !== 1 ||
      !expected.includes(host) ||
      ((headers.origin || req.method === "POST") &&
        (headers.origin?.length !== 1 || headers.origin[0] !== origin))
    )
      throw new Problem(403, "wrong_origin", "This request did not come from Parallax.");

    const [path, query] = (req.url ?? "").split("?", 2);
    const token = cookie(req, cookieName);
    const valid = () => !google || google.valid(token);
    if (req.method === "GET") {
      if (path && send?.(path, res)) return;
      if (path === "/api/v1/health") return json(res, 200, { ok: true });
      if (google && path === login) {
        const attempt = google.begin();
        res.setHeader(
          "Set-Cookie",
          stateCookie + "=" + attempt.state + "; Path=/; Max-Age=600; HttpOnly; Secure; SameSite=Lax",
        );
        return redirect(res, attempt.location);
      }
      if (google && path === callback) {
        const params = new URLSearchParams(query);
        const param = (key: string) => (params.getAll(key).length === 1 ? params.get(key)! : undefined);
        const value = await google.finish(cookie(req, stateCookie), param("state"), param("code"));
        const cookies = [stateCookie + "=; Path=/; Max-Age=0; HttpOnly; Secure; SameSite=Lax"];
        if (value) cookies.push(session(value));
        res.setHeader("Set-Cookie", cookies);
        return redirect(res, value ? "/" : "/sign-in.html#denied");
      }
    }
    const authenticate = () => {
      if (!valid()) throw new Problem(401, "not_signed_in", "Sign in with Google.");
    };
    authenticate();
    const route = path?.replace(/^\/api\/v1\//, "/api/") ?? "";
    if (req.method === "POST" && (options.actions || google)) {
      const data = await body(req);
      authenticate();
      const device = /^\/api\/v1\/devices\/([\w-]+)\/remove$/.exec(path!)?.[1];
      if (google && token && (path === "/api/v1/auth/logout" || device)) {
        if (!google.remove(token, device)) throw new Problem(404, "device_missing", "Session unavailable.");
        if (!device) res.setHeader("Set-Cookie", session(""));
        events.changed();
        return json(res, 200, {});
      }
      const actions = options.actions;
      if (actions) {
        if (route === "/api/save") return json(res, 200, actions.save(data));
        if (route === "/api/settings") actions.settings(data);
        else {
          const match = /^\/api\/story\/([\w-]+)\/([a-z]+)$/.exec(route);
          if (!match) throw new Problem(404, "not_found", "Nothing here.");
          const id = match[1]!,
            op = match[2]!;
          if (op === "ask") {
            const reply = actions.ask(id, data);
            if (path?.startsWith("/api/v1/")) return json(res, 200, reply);
          } else actions.change(id, op, data);
          return json(res, 200, op === "delete" ? {} : story(file, id, clock(), options.busy));
        }
      }
    }
    if (req.method !== "GET" && !(options.actions && req.method === "POST" && route === "/api/settings"))
      throw new Problem(405, "method_not_allowed", "Read-only server.");
    if (path === "/api/v1/devices" && google && token)
      return json(res, 200, { devices: google.devices(token) });
    if (route === "/api/events") return events.open(res, valid);
    if (route === "/api/settings") {
      try {
        const { limits, calls } = readSnapshot(file, clock());
        return json(res, 200, {
          limits,
          used: {
            searches: calls.searches.day,
            aiRequests: calls["AI requests"].day,
            social: calls.social.day,
          },
          search: options.search?.() ?? false,
          googleSignIn: !!google,
        });
      } catch {
        throw new Problem(503, "ledger_unavailable", "Cannot read desk usage.");
      }
    }
    if (route === "/api/status") return json(res, 200, options.status?.() ?? { version: "read-only" });
    if (route === "/api/desk")
      return json(res, 200, { ...desk(file, options.busy), search: options.search?.() ?? false });
    const id = /^\/api\/story\/([\w-]+)$/.exec(route)?.[1];
    if (id) {
      const view = story(file, id, clock(), options.busy);
      if (view) return json(res, 200, view);
      throw new Problem(404, "story_not_found", "This story is no longer on the desk.");
    }
    throw new Problem(404, "not_found", "Nothing here.");
  }
  const server = createServer((req, res) => {
    handle(req, res).catch((error) => {
      if (res.headersSent) return res.destroy();
      const problem =
        error instanceof Problem ? error : new Problem(503, "stories_unavailable", "Cannot read stories.");
      json(res, problem.status, { error: problem.message, code: problem.code });
    });
  });
  return server.listen(port, bind);
}

export function listenLocal(file: string, port: number, clock = Date.now) {
  return listen(file, port, { clock });
}
