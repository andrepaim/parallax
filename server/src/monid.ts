import { readFileSync } from "node:fs";
import { Limit, type UserStore } from "./store.js";
import { ProviderError } from "./worker.js";
import { z } from "zod";

const routes = {
  search: ["tinyfish", "/free/search", "searches", "results"],
  pages: ["tinyfish", "/free/fetch", "pages", "results"],
  post: ["sft", "/free/reddit/post", "social", ""],
  comments: ["sft", "/free/reddit/comments", "social", "comments"],
  reddit: ["sft", "/free/reddit/search", "social", "posts"],
  x: ["sft", "/free/x/replies", "social", "replies"],
} as const;
const zero = z.object({ currency: z.literal("USD"), value: z.literal(0) }).strict();
const price = z.object({ type: z.enum(["PER_CALL", "PER_RESULT"]), amount: zero }).strict();
const record = z.record(z.string(), z.unknown());
export async function bounded(result: Response, max = 6 * 1024 * 1024) {
  if (!result.body) throw new ProviderError("Empty provider response.");
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of result.body) {
    size += chunk.length;
    if (size > max) throw new ProviderError("Provider response too large.");
    chunks.push(Buffer.from(chunk));
  }
  return record.parse(JSON.parse(Buffer.concat(chunks).toString()));
}

export function keyFile(file: string) {
  try {
    return readFileSync(file, "utf8")
      .match(/^\s*(?:export )?MONID_API_KEY=(.*)$/m)?.[1]
      ?.trim()
      .replace(/^["']|["']$/g, "");
  } catch {
    return;
  }
}
export class MonidAccount {
  free = new Set<string>();
  stopped = "";
  retryAt = 0;
}
export class Monid {
  get stopped() {
    return this.account.stopped;
  }
  private throttle(): never {
    this.account.retryAt = Date.now() + 3600000;
    throw new Limit("Monid", this.account.retryAt);
  }
  get available() {
    return !this.stopped && !!this.key();
  }
  constructor(
    private store: UserStore,
    private key: () => string | undefined,
    private send = fetch,
    private account = new MonidAccount(),
  ) {}
  private async post(method: string, body: unknown, signal: AbortSignal) {
    const key = this.key();
    if (!key || this.stopped) throw new ProviderError(this.stopped || "Configure Monid on the server.");
    const response = await this.send("https://api.monid.ai/v1/" + method, {
      method: "POST",
      redirect: "error",
      signal: AbortSignal.any([signal, AbortSignal.timeout(50000)]),
      headers: { authorization: "Bearer " + key, "content-type": "application/json" },
      body: JSON.stringify(body),
    });
    if ([401, 402, 403].includes(response.status)) this.account.stopped = "Monid refused the key.";
    if (response.status === 429) this.throttle();
    if (!response.ok) throw new ProviderError(this.stopped || "Search request failed.");
    return bounded(response);
  }
  async run(route: keyof typeof routes, params: Record<string, unknown>, signal: AbortSignal) {
    if (this.account.retryAt > Date.now()) throw new Limit("Monid", this.account.retryAt);
    const [provider, endpoint, bucket, list] = routes[route],
      target = { provider, endpoint };
    if (!this.account.free.has(route)) {
      const result = await this.post("inspect", target, signal);
      if (!price.safeParse(result.price).success) {
        this.account.stopped = "Monid did not confirm a free route.";
        throw new ProviderError(this.stopped);
      }
      this.account.free.add(route);
    }
    signal.throwIfAborted();
    if (this.stopped || !this.available) throw new ProviderError(this.stopped || "Monid is unavailable.");
    this.store.take(
      bucket,
      route === "pages" ? z.array(z.string()).min(1).max(10).parse(params.urls).length : 1,
    );
    const reply = await this.post(
      "run",
      { ...target, input: { [route === "search" ? "queryParams" : "body"]: params } },
      signal,
    );
    if (!zero.safeParse(reply.cost).success) {
      this.account.stopped = "Monid did not confirm zero cost. Calls stopped.";
      throw new ProviderError(this.stopped);
    }
    const status = record.parse(reply.providerResponse).httpStatus;
    if (status === 429) this.throttle();
    if (status !== 200 || reply.status !== "COMPLETED")
      throw new ProviderError("The provider could not complete the request.");
    const output = record.parse(reply.output);
    return list ? z.array(record).parse(output[list]) : [output];
  }
}
