import { readFileSync } from "node:fs";
import { createServer, type ServerResponse } from "node:http";
import { join } from "node:path";

const types = new Map([
  ["/", "text/html; charset=utf-8"],
  ["/sign-in.html", "text/html; charset=utf-8"],
  ["/desk.js", "text/javascript; charset=utf-8"],
  ["/desk.css", "text/css; charset=utf-8"],
  ["/icon.svg", "image/svg+xml"],
  ["/story.webp", "image/webp"],
  ["/icon-192.png", "image/png"],
  ["/icon-512.png", "image/png"],
  ["/manifest.webmanifest", "application/manifest+json"],
]);
export function assets(directory: string) {
  const files = new Map(
    [...types].map(([path, type]) => [
      path,
      {
        type,
        bytes: readFileSync(
          join(directory, path === "/" ? "index.html" : path),
        ),
      },
    ]),
  );
  return (path: string, res: ServerResponse) => {
    const file = files.get(path);
    if (!file) return false;
    res.writeHead(200, {
      "Content-Type": file.type,
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      "Referrer-Policy": "no-referrer",
      "Cross-Origin-Resource-Policy": "same-origin",
      "X-Frame-Options": "DENY",
      "Content-Security-Policy":
        "default-src 'none'; script-src 'self'; connect-src 'self'; style-src 'self' https://fonts.googleapis.com; font-src https://fonts.gstatic.com; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; manifest-src 'self'",
    });
    res.end(file.bytes);
    return true;
  };
}
if (import.meta.main) {
  const send = assets("public");
  createServer((req, res) => {
    if (
      (req.method === "GET" || req.method === "HEAD") &&
      send(req.url?.split("?")[0] ?? "", res)
    )
      return;
    res.writeHead(404).end();
  }).listen(8080, "0.0.0.0");
}
