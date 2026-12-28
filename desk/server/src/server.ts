import { createServer, type ServerResponse } from "node:http";
import { desk, story } from "./stories.js";
import { readSnapshot } from "./ledger.js";

function json(response: ServerResponse, status: number, body: unknown) {
  response.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    "Cross-Origin-Resource-Policy": "same-origin",
    "X-Frame-Options": "DENY",
    "Content-Security-Policy": "default-src 'none'; frame-ancestors 'none'",
  });
  response.end(JSON.stringify(body));
}

// This reader has no authentication or provider credentials. Always bind locally.
export function listenLocal(file: string, port: number, clock = Date.now) {
  const server = createServer((request, response) => {
    const headers = request.headersDistinct;
    const host = headers.host?.[0]?.toLowerCase();
    const local = ["127.0.0.1:" + request.socket.localPort, "localhost:" + request.socket.localPort];
    if (headers.host?.length !== 1 || !host || !local.includes(host) ||
        (headers.origin && (headers.origin.length !== 1 || headers.origin[0] !== "http://" + host))) {
      return json(response, 403, { error: "Open Parallax locally.", code: "wrong_origin" });
    }
    if (request.method !== "GET") {
      response.setHeader("Allow", "GET");
      return json(response, 405, { error: "Read-only server.", code: "method_not_allowed" });
    }

    const path = request.url?.split("?", 1)[0] ?? "";
    switch (path) {
      case "/api/v1/health":
        return json(response, 200, { ok: true });
      case "/api/settings":
      case "/api/v1/settings": {
        try {
          const { limits, calls } = readSnapshot(file);
          return json(response, 200, {
            limits,
            used: { searches: calls.searches.day, aiRequests: calls["AI requests"].day, social: calls.social.day },
            search: false,
            googleSignIn: false,
          });
        } catch {
          return json(response, 503, { error: "Cannot read desk usage.", code: "ledger_unavailable" });
        }
      }
      default: {
        try {
          if (path === "/api/desk" || path === "/api/v1/desk") return json(response, 200, desk(file));
          const id = /^\/api\/(?:v1\/)?story\/([A-Za-z0-9_-]+)$/.exec(path)?.[1];
          if (id) {
            const view = story(file, id, clock());
            if (view) return json(response, 200, view);
            return json(response, 404, { error: "This story is no longer on the desk.", code: "story_not_found" });
          }
          return json(response, 404, { error: "Nothing here.", code: "not_found" });
        } catch {
          return json(response, 503, { error: "Cannot read stories.", code: "stories_unavailable" });
        }
      }
    }
  });
  return server.listen(port, "127.0.0.1");
}
