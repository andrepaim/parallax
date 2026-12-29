import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Store } from "../src/store.js";
import { Mutations } from "../src/mutations.js";
import { backup, restore } from "../src/backup.js";
import { createHash } from "node:crypto";
import { once } from "node:events";
import { request, type IncomingMessage } from "node:http";
import { exportJWK, generateKeyPair, SignJWT } from "jose";
import { Google, callback, login, cookieName, stateCookie, googleExchange } from "../src/auth.js";
import { Events } from "../src/events.js";
import { listen } from "../src/server.js";

const origin = "https://desk.example";
const owner = "owner@gmail.com";

test("state, PKCE, verified owner and nonce bind an exchange to its browser", async () => {
  let time = 0,
    nonce = "",
    challenge = "",
    email = owner,
    verified = true;
  const auth = new Google(
    origin,
    owner,
    "id",
    async (_, verifier) => {
      assert.equal(createHash("sha256").update(verifier).digest("base64url"), challenge);
      return { email, email_verified: verified, sub: "1", nonce };
    },
    () => time,
  );
  const start = () => {
    const attempt = auth.begin();
    const params = new URL(attempt.location).searchParams;
    nonce = params.get("nonce")!;
    challenge = params.get("code_challenge")!;
    return attempt.state;
  };
  const finish = (id: string) => auth.finish(id, id, "code");
  const first = start();
  assert.equal(await auth.finish("wrong", first, "code"), undefined);
  const token = await finish(first);
  assert(auth.valid(token));
  assert.equal(await finish(first), undefined);
  for (email of ["o.wner@gmail.com", "owner+test@gmail.com", "other@gmail.com"])
    assert(!(await finish(start())));
  email = owner;
  verified = false;
  assert(!(await finish(start())));
  verified = true;
  const bad = start();
  nonce = "wrong";
  assert(!(await finish(bad)));
  const old = start();
  time = 600000;
  assert(!(await finish(old)));
  time = 43200000;
  assert(!auth.valid(token));
});

test("no unsigned login, no redirect to a supplied endpoint", async () => {
  const exchange = googleExchange(
    { client_id: "id", client_secret: "secret", redirect_uris: [] },
    origin + callback,
    async (url, config) => {
      assert.equal(url, "https://oauth2.googleapis.com/token");
      assert.equal(config?.redirect, "error");
      return Response.json({ email: owner, email_verified: true });
    },
  );
  await assert.rejects(exchange("a", "b"));
  assert.throws(() => new Google("http://example.com", owner, "id", exchange));
  assert.throws(() => new Google(origin, "other@gmail.com\n" + owner, "id", exchange));
});

test("Google exchange verifies signed ID tokens against cached Google keys and the configured client", async () => {
  const { publicKey, privateKey } = await generateKeyPair("RS256");
  const jwk = { ...(await exportJWK(publicKey)), kid: "test", alg: "RS256" };
  const now = Math.floor(Date.now() / 1000);
  const profile = { email: owner, email_verified: true, sub: "1", nonce: "test-nonce" };
  const claims = { ...profile, iss: "https://accounts.google.com", aud: "id", iat: now, exp: now + 3600 };
  let downloads = 0;
  const exchange = googleExchange(
    { client_id: "id", client_secret: "secret", redirect_uris: [] },
    origin + callback,
    async (url, options) => {
      if (url === "https://oauth2.googleapis.com/token") {
        assert(options?.body instanceof URLSearchParams);
        return Response.json({ id_token: options.body.get("code") });
      }
      assert.equal(String(url), "https://www.googleapis.com/oauth2/v3/certs");
      downloads++;
      return Response.json({ keys: [jwk] });
    },
  );
  const sign = (changes: Record<string, unknown>, key = privateKey) =>
    new SignJWT({ ...claims, ...changes }).setProtectedHeader({ alg: "RS256", kid: jwk.kid }).sign(key);
  assert.deepEqual(await exchange(await sign({}), "verifier"), profile);
  assert.deepEqual(await exchange(await sign({ iss: "accounts.google.com", azp: "id" }), "verifier"), profile);
  assert.equal(downloads, 1);
  const other = await generateKeyPair("RS256");
  await assert.rejects(exchange(await sign({}, other.privateKey), "verifier"));
  for (const invalid of [
    { iss: "https://other.example" },
    { aud: "other" },
    { aud: ["id", "other"] },
    { azp: "other" },
    { exp: undefined },
    { exp: now - 1 },
    { exp: now + 90000 },
    { iat: undefined },
    { iat: now + 120 },
  ]) {
    await assert.rejects(exchange(await sign(invalid), "verifier"));
  }
});

async function hosted(t: TestContext, file = "missing") {
  let nonce = "";
  const google = new Google(origin, owner, "id", async () => ({
    nonce,
    email: owner,
    email_verified: true,
    sub: "1",
  }));
  const events = new Events();
  const server = listen(file, 0, { google, events });
  await once(server, "listening");
  t.after(() => {
    events.close();
    server.close();
  });
  const addr = server.address();
  assert(addr && typeof addr === "object");
  const port = addr.port;
  const sessions=new Map<string,string>();
  function send(path: string, cookie = "", method = "GET", source = origin, host = "desk.example") {
    return new Promise<IncomingMessage>((resolve, reject) => {
      const req = request(
        {
          port,
          hostname: "127.0.0.1",
          path,
          method,
          headers: {
            host,
            cookie,
            "X-Parallax-Session":sessions.get(cookie)??"",
            origin: source,
            "content-type": "application/json",
            "X-Forwarded-Email": owner,
            authorization: "Bearer forged",
          },
        },
        resolve,
      );
      req.on("error", reject);
      req.end(method === "POST" ? "{}" : undefined);
    });
  }
  async function signIn() {
    const init = await send(login);
    const params = new URL(init.headers.location!).searchParams;
    nonce = params.get("nonce")!;
    const state = params.get("state");
    assert.match(init.headers["set-cookie"]![0]!, /SameSite=Lax/);
    const done = await send(callback + "?state=" + state + "&code=a", stateCookie + "=" + state);
    assert.equal(done.headers.location, "/");
    const session = done.headers["set-cookie"]![1]!;
    assert(session.startsWith(cookieName + "="));
    assert.match(session, /HttpOnly; Secure; SameSite=Strict/);
    const cookie=session.split(";")[0]!;
    sessions.set(cookie,google.session(cookie.slice(cookieName.length+1))!.id);
    return cookie;
  }
  return { signIn, send, events };
}

test("restoring a signed-in desk requires fresh owner authentication", async (t) => {
  const dir = mkdtempSync(join(tmpdir(), "desk-login-"));
  const file = join(dir, "original", "desk.db");
  const copy = join(dir, "snapshot.db");
  const target = join(dir, "restored", "desk.db");
  const original = new Store(file, Date.now, owner);
  t.after(() => {
    original.close();
    rmSync(dir, { recursive: true, force: true });
  });
  const id = new Mutations(original, () => {}).save({ text: "https://example.org/test" }).saved[0]!.id;
  const path = "/api/v1/story/" + id;
  const first = await hosted(t, file);
  const session = await first.signIn();
  const before = await first.send(path, session);
  assert.equal(before.statusCode, 200);
  before.resume();
  backup(file, copy);
  const logout = await first.send("/api/v1/auth/logout", session, "POST");
  assert.equal(logout.statusCode, 200);
  logout.resume();
  restore(copy, target);
  const fresh = await hosted(t, target);
  const stale = await fresh.send(path, session);
  assert.equal(stale.statusCode, 401);
  stale.resume();
  const after = await fresh.send(path, await fresh.signIn());
  assert.equal(after.statusCode, 200);
  let reply = "";
  for await (const chunk of after) reply += chunk;
  assert.equal(JSON.parse(reply).id, id);
});

test("hosted data, events, logout and other-device revocation require a live session", async (t) => {
  const { send, signIn, events } = await hosted(t);
  for (const path of ["/api/desk", "/api/v1/desk", "/api/v1/events", "/api/v1/story/s", "/api/v1/devices", "/api/v1/status"])
    assert.equal((await send(path)).statusCode, 401);
  assert.equal((await send(login, "", "GET", origin, "foreign.example")).statusCode, 403);
  const a = await signIn(),
    b = await signIn();
  const path = "/api/v1/devices";
  assert.equal((await send(path, a + "; " + a)).statusCode, 401);
  const list = await send(path, a);
  let raw = "";
  for await (const chunk of list) raw += chunk;
  assert(!raw.includes(a.split("=")[1]!));
  const other = JSON.parse(raw).devices.find((d: { current: boolean }) => !d.current);
  const stream = await send("/api/v1/events", b);
  const messages: string[] = [];
  stream.on("data", (data) => messages.push(data.toString()));
  const ended = once(stream, "end");
  events.changed("abc");
  assert.equal((await send(path + "/" + other.id + "/remove", a, "POST")).statusCode, 200);
  events.changed("private");
  await ended;
  assert.match(messages.join(""), /data: abc/);
  assert(!messages.join("").includes("private"));
  assert.equal((await send(path, b)).statusCode, 401);
  assert.equal((await send("/api/v1/auth/logout", a, "POST", "https://other.example")).statusCode, 403);
  assert.equal((await send("/api/v1/auth/logout", a, "POST")).statusCode, 200);
  assert.equal((await send(path, a)).statusCode, 401);
});
