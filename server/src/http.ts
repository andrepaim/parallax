import type { IncomingMessage } from "node:http";

export class Problem extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
  ) {
    super(message);
  }
}

export function cookie(req: IncomingMessage, name: string) {
  const values = (req.headers.cookie ?? "")
    .split(";")
    .map((s) => s.trim())
    .filter((s) => s.startsWith(name + "="));
  if (values.length === 1) return values[0]!.slice(name.length + 1);
}

export async function body(req: IncomingMessage) {
  if (
    req.headersDistinct["content-type"]?.length !== 1 ||
    req.headers["content-type"]?.split(";")[0]?.trim() !== "application/json"
  )
    throw new Problem(415, "content_type", "Send JSON.");
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req.iterator({ destroyOnReturn: false })) {
    size += chunk.length;
    if (size > 200000) {
      req.resume();
      throw new Problem(413, "too_large", "That text is too long.");
    }
    chunks.push(chunk);
  }
  try {
    const value: unknown = JSON.parse(Buffer.concat(chunks).toString());
    if (value && typeof value === "object" && !Array.isArray(value)) return value as Record<string, unknown>;
  } catch {
    /* Return the same error for all malformed inputs. */
  }
  throw new Problem(400, "bad_json", "Send JSON.");
}
