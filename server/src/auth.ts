import { createHash, randomBytes } from "node:crypto";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { createRemoteJWKSet, customFetch, jwtVerify } from "jose";
import { z } from "zod";

export const login = "/api/v1/auth/google";
export const callback = login + "/callback";
export const cookieName = "__Host-parallax";
export const stateCookie = cookieName + "-state";
export const lifetime = 43200;

const random = () => randomBytes(32).toString("base64url");
const digest = (text: string) => createHash("sha256").update(text).digest("base64url");
const clientSchema = z.object({
  client_id: z.string().endsWith(".apps.googleusercontent.com"),
  client_secret: z.string().trim().min(1),
  redirect_uris: z.array(z.string()),
});
type Identity = { email: string; email_verified: boolean; nonce: string; sub: string };
type Exchange = (code: string, verifier: string) => Promise<Identity>;
const identity = z.object({
  email: z.string(),
  email_verified: z.boolean(),
  nonce: z.string(),
  sub: z.string().trim().min(1),
});

export function googleExchange(
  client: z.infer<typeof clientSchema>,
  redirect: string,
  send = fetch,
): Exchange {
  const keys = createRemoteJWKSet(new URL("https://www.googleapis.com/oauth2/v3/certs"), {
    [customFetch]: send,
  });
  return async (code, key) => {
    const result = await send("https://oauth2.googleapis.com/token", {
      method: "POST",
      redirect: "error",
      signal: AbortSignal.timeout(15000),
      body: new URLSearchParams({
        grant_type: "authorization_code",
        code,
        code_verifier: key,
        redirect_uri: redirect,
        client_id: client.client_id,
        client_secret: client.client_secret,
      }),
    });
    if (!result.ok) throw Error("Google login failed");
    const { id_token } = z.object({ id_token: z.string().min(1) }).parse(await result.json());
    const { payload: claims } = await jwtVerify(id_token, keys, {
      algorithms: ["RS256"],
      issuer: ["https://accounts.google.com", "accounts.google.com"],
      audience: client.client_id,
      requiredClaims: ["exp", "iat"],
    });
    // Accept only this client and tokens that expire within 24 hours.
    const now = Date.now() / 1000;
    if (
      Array.isArray(claims.aud) ||
      (claims.azp !== undefined && claims.azp !== client.client_id) ||
      !claims.exp ||
      claims.exp >= now + 86400 ||
      !claims.iat ||
      claims.iat > now + 30
    )
      throw Error("Invalid identity");
    return identity.parse(claims);
  };
}

function trim<T extends { expires: number }>(map: Map<string, T>, now: number, max: number) {
  for (const [id, value] of map) if (value.expires <= now) map.delete(id);
  if (map.size >= max) map.delete(map.keys().next().value!);
}

export class Google {
  private attempts = new Map<string, { verifier: string; nonce: string; expires: number }>();
  private sessions = new Map<string, { id: string; created: number; expires: number }>();

  constructor(
    readonly origin: string,
    private owner: string,
    private clientId: string,
    private exchange: Exchange,
    private now: () => number = Date.now,
  ) {
    const url = new URL(origin);
    if (url.protocol !== "https:" || url.origin !== origin || !/^[A-Za-z0-9.]+@gmail\.com$/.test(owner))
      throw Error("Invalid origin or owner");
  }

  begin() {
    trim(this.attempts, this.now(), 256);
    const state = random(),
      verifier = random(),
      nonce = random();
    this.attempts.set(state, { verifier, nonce, expires: this.now() + 600000 });
    const query = new URLSearchParams({
      client_id: this.clientId,
      redirect_uri: this.origin + callback,
      response_type: "code",
      scope: "openid email",
      prompt: "select_account",
      state,
      nonce,
      code_challenge_method: "S256",
      code_challenge: digest(verifier),
    });
    return { state, location: "https://accounts.google.com/o/oauth2/v2/auth?" + query };
  }

  async finish(browser: string | undefined, state: string | undefined, code: string | undefined) {
    if (!state || browser !== state) return;
    const attempt = this.attempts.get(state);
    this.attempts.delete(state);
    if (!attempt || attempt.expires <= this.now() || !code?.trim()) return;
    try {
      const account = await this.exchange(code, attempt.verifier);
      if (
        !account.email_verified ||
        !account.sub.trim() ||
        account.nonce !== attempt.nonce ||
        account.email.toLowerCase() !== this.owner.toLowerCase() ||
        attempt.expires <= this.now()
      )
        return;
      const session = random(),
        created = this.now();
      trim(this.sessions, created, 32);
      this.sessions.set(digest(session), { id: random(), created, expires: created + lifetime * 1000 });
      return session;
    } catch {
      return;
    }
  }

  valid(token?: string) {
    return !!token && (this.sessions.get(digest(token))?.expires ?? 0) > this.now();
  }
  devices(token: string) {
    trim(this.sessions, this.now(), 33);
    return [...this.sessions].map(([key, value]) => ({ ...value, current: key === digest(token) }));
  }
  remove(token: string, id?: string) {
    const current = digest(token);
    if (!id) return this.sessions.delete(current);
    for (const [key, item] of this.sessions)
      if (item.id === id && key !== current) return this.sessions.delete(key);
    return false;
  }
}

export function access(config: string, env = process.env) {
  const bind = env.PARALLAX_BIND ?? "127.0.0.1";
  const origin = env.PARALLAX_ORIGIN;
  if (bind !== "127.0.0.1" && (bind !== "0.0.0.0" || !origin)) throw Error("Unsafe bind");
  if (origin === undefined) return { bind };
  const read = (file: string) => readFileSync(join(config, "google", file), "utf8").trim();
  const client = clientSchema.parse(JSON.parse(read("client.json")).web);
  if (!client.redirect_uris.includes(origin + callback)) throw Error("Missing callback");
  return {
    bind,
    google: new Google(
      origin,
      read("owner-email"),
      client.client_id,
      googleExchange(client, origin + callback),
    ),
  };
}
