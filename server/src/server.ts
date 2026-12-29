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

export type Desk = {
  actions?: Mutations;
  search?: () => boolean;
  status?: () => unknown;
  busy?: (id: string) => boolean;
  events?: Events;
};
type Options = Desk & {
  web?: string;
  bind?: string;
  google?: Google;
  desks?: ReadonlyMap<string, Desk>;
  clock?: () => number;
};
export function listen(file: string, port: number, options: Options = {}) {
  const { bind = "127.0.0.1", google, clock = Date.now } = options;
  if (bind !== "127.0.0.1" && !google) throw Error("Hosted mode requires sign-in");

  const fallbackEvents = new Events();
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
    const account = google?.session(token);
    const userId = account?.userId ?? "local";
    const current = options.desks ? options.desks.get(userId) : options;
    if (!current) throw new Problem(401, "not_signed_in", "Sign in with Google.");
    const events = current.events ?? fallbackEvents;
    // A different tab can replace the cookie while this tab still has a draft.
    // The public session ID can only reject a stale request, never grant access.
    const expectedSession =
      path === "/api/v1/events"
        ? new URLSearchParams(query).get("session")
        : req.headers["x-parallax-session"];
    if (account && (expectedSession != null || req.method === "POST") && expectedSession !== account.id)
      throw new Problem(409, "session_changed", "The signed-in account changed. Reload the desk.");
    if (req.method === "GET" && path === "/api/v1/me")
      return json(
        res,
        200,
        account
          ? { id: userId, email: account.email, session: account.id, expires: account.expires }
          : { id: userId },
      );
    const route = path ?? "";
    if (req.method === "POST" && (current.actions || google)) {
      const data = await body(req);
      authenticate();
      const device = /^\/api\/v1\/devices\/([\w-]+)\/remove$/.exec(path!)?.[1];
      if (google && token && (path === "/api/v1/auth/logout" || device)) {
        if (!google.remove(token, device)) throw new Problem(404, "device_missing", "Session unavailable.");
        if (!device) res.setHeader("Set-Cookie", session(""));
        events.changed();
        return json(res, 200, {});
      }
      const actions = current.actions;
      if (actions) {
        if (route === "/api/v1/save") return json(res, 200, actions.save(data));
        if (route === "/api/v1/settings") actions.settings(data);
        else {
          const match = /^\/api\/v1\/story\/([\w-]+)\/([a-z]+)$/.exec(route);
          if (!match) throw new Problem(404, "not_found", "Nothing here.");
          const id = match[1]!,
            op = match[2]!;
          if (op === "ask") return json(res, 200, actions.ask(id, data));
          actions.change(id, op, data);
          return json(res, 200, op === "delete" ? {} : story(file, id, clock(), current.busy, userId));
        }
      }
    }
    if (req.method !== "GET" && !(current.actions && req.method === "POST" && route === "/api/v1/settings"))
      throw new Problem(405, "method_not_allowed", "Read-only server.");
    if (path === "/api/v1/devices" && google && token)
      return json(res, 200, { devices: google.devices(token) });
    if (route === "/api/v1/events") return events.open(res, valid);
    if (route === "/api/v1/settings") {
      try {
        const { limits, calls } = readSnapshot(file, clock(), userId);
        return json(res, 200, {
          limits,
          used: {
            searches: calls.searches.day,
            aiRequests: calls["AI requests"].day,
            social: calls.social.day,
          },
          search: current.search?.() ?? false,
          googleSignIn: !!google,
        });
      } catch {
        throw new Problem(503, "ledger_unavailable", "Cannot read desk usage.");
      }
    }
    if (route === "/api/v1/status") return json(res, 200, current.status?.() ?? { version: "read-only" });
    if (route === "/api/v1/desk")
      return json(res, 200, { ...desk(file, current.busy, userId), search: current.search?.() ?? false });
    const id = /^\/api\/v1\/story\/([\w-]+)$/.exec(route)?.[1];
    if (id) {
      const view = story(file, id, clock(), current.busy, userId);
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
