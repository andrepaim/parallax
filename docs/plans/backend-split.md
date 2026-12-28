# Backend on a VPS, separate interfaces · Plan

**Status: proposed on 28 December 2026. Nothing is built, and the three [decisions](#decisions) are open.** Follows the [desk plan](desk.md).

## Goal

The desk's server runs all day in Docker on a VPS. The web page becomes a separate client of it, and a future Android app is a second client. One reader, one server, one set of stories: what is read on the phone is read on the PC.

Out of scope: several users, moving the legacy app's data, and building the Android app itself.

## What the code allows today

| Already in place | Where |
| --- | --- |
| The page uses only JSON calls and one event stream | `desk.js`, `/api/*` |
| Jobs resume after a restart, from the last finished step | `Store.kt`, `Engine.kt` |
| Data and key folders can be moved with `XDG_DATA_HOME` and `XDG_CONFIG_HOME` | `Main.kt` |
| Page reading refuses private addresses, which covers Docker's and Tailscale's IPv4 networks | `PublicWeb.kt` |
| "Seen" is stored on the server, by the server's clock | `Engine.seen` |

| In the way | Where |
| --- | --- |
| No sign-in. Safety comes from listening only on `127.0.0.1` | `Server.kt` |
| `Host` and `Origin` must be the local address, over plain HTTP | `Server.kt` |
| The page is packed inside the server | `src/main/resources/web` |
| Sending pasted text or a question twice creates it twice. Links are safe | `Engine.save`, `Engine.ask` |
| Messages tell the reader to fix things "on this PC" | `desk.js`, `Codex.kt`, `Monid.kt` |
| The build needs seven files from the Android folder | `desk/build.gradle.kts` |

## Target

```text
Browser ─┐                         VPS, Docker Compose
         ├─ HTTPS ─ Tailscale ─┬─ web     Caddy: page files, passes /api on
Android ─┘   (or a domain)     └─ server  Kotlin: API, jobs, Codex CLI
                                    └─ volumes: stories · Codex sign-in · Monid key
```

- **Two images.** `web` can be updated without interrupting jobs in `server`.
- **One address.** The page and API share an origin, so there is no CORS, and the event stream can use a cookie.
- **`server` publishes no port.** Only `web` can reach it.
- **The PC version still works.** `desk/parallax` serves the page folder itself, on `127.0.0.1`, without sign-in.
- **The Kotlin server, SQLite and the job queue stay.** One reader does not need a framework, PostgreSQL or a separate worker.

## Decisions

| Question | Proposal | Why, and the alternative |
| --- | --- | --- |
| Who can reach it | **Tailscale only**, plus sign-in | The API can spend the ChatGPT plan and holds reading history. A public domain also works with the same images: Caddy gets the certificate, and ports 80 and 443 open. The phone then needs no Tailscale app |
| How AI requests sign in | **ChatGPT plan, with its own `codex login --device-auth` on the VPS** | No extra cost. OpenAI recommends an API key for automation and treats plan sign-in as an advanced option for trusted private machines. An API key is billed per use |
| Android | **A new thin client**, installed beside the legacy app | The legacy app does its own searching and AI work on the phone, which the server now does |

Never copy the PC's `auth.json` to the VPS. OpenAI says to use one file per machine, because one machine renewing it can sign the other out.

The rest of this plan assumes the three proposals. Changing the first affects only `deploy/` and the exposure tests. Changing the second affects only the sign-in command on the VPS.

## Interface details

### API

Every path below starts with `/api/v1`. Bodies are JSON, at most 200,000 bytes as today.

| Request | Purpose | Change from today |
| --- | --- | --- |
| `GET /health` | `{"ok":true}`, without sign-in | New |
| `POST /pair` | Exchange a pairing code for a device token | New |
| `GET /status` | Codex, Monid, overdue jobs, server version | New |
| `GET /devices`, `POST /devices/{id}/remove` | List and remove devices | New |
| `GET /desk`, `GET /story/{id}`, `GET /settings`, `POST /settings` | As today | Path only |
| `GET /events` | Names the story that changed | Path only |
| `POST /save` | Save links or text | Optional `requestId` |
| `POST /story/{id}/ask` | Ask a question | Optional `requestId` |
| `POST /story/{id}/{seen,refresh,follow,move,text,again,forget,delete,restore}` | As today | Path only |

- An error is `{"error": "English text", "code": "not_signed_in"}`. Codes are part of the contract and the text is not.
- A story and a row gain `problemCode` and `retryAt` beside `problem`.
- `requestId` is a UUID. The server keeps it for seven days with the reply's story or question ID, saved in the same transaction. A repeat returns that ID.
- `/api/*` without a version is removed in the same change, because the page is its only client.

### Sign-in

| Rule | Detail |
| --- | --- |
| Pairing code | 128 random bits, valid for ten minutes, once. Only its hash is stored. It sits after `#` in the link, so it does not reach a server log |
| Device token | 256 random bits. Only its SHA-256 hash is stored. It does not expire on the server, and removing the device ends it. Browsers limit how long a cookie lasts, so each visit renews it |
| Browser | `/pair` sets the cookie `__Host-parallax`. The token never appears in the reply body |
| App | `/pair` with `"client":"app"` returns the token once |
| `Origin` | A request that sends one must send the right one. A change made with a cookie must send one. A change made with an `Authorization` header need not |
| Removed device | Its next request gets 401, and its open event stream closes |
| Local mode | On loopback without `PARALLAX_ORIGIN`, no sign-in, and today's `Host` and `Origin` rules apply |

Three new tables, created if missing, so an existing `desk.db` opens unchanged: `device(id, name, token_hash, created_at, seen_at)`, `pairing(code_hash, name, expires_at)` and `request(id, result, at)`. `pair` and `backup` run as a second process beside the server, so they must not take `desk.lock`.

### Settings of the server

| Variable | Default | Meaning |
| --- | --- | --- |
| `PARALLAX_BIND` | `127.0.0.1` | Address to listen on. The container uses `0.0.0.0` |
| `PARALLAX_ORIGIN` | none | The public address, such as `https://parallax.example.ts.net`. Turns sign-in on |
| `XDG_DATA_HOME`, `XDG_CONFIG_HOME` | as today | Stories, and the Monid key |
| `CODEX_HOME` | `~/.codex` | Codex sign-in |

## Order of work

Each phase is one pull request or a few, and leaves the PC version working.

### Phase 0. Can a VPS read the news?

**Files:** `desk/Dockerfile`, `desk/Dockerfile.dockerignore`. No application code.

This comes first because it can stop the plan. The desk plan already warns that sites answer cloud servers differently.

1. Write `desk/Dockerfile`: build with a JDK, run on a slim JRE, and add a pinned Codex CLI (0.180.0 is the version in use). The build context is the repository root, because of the seven Android files. The ignore file admits only those and `desk/`.
2. Sign in to Codex on the VPS and add the Monid key.
3. Stop the desk on the PC, because both count towards the same Monid limits.
4. Run the existing `probe` command with the same ten links as step 0.

| Check | PC, 26 December | Continue if the VPS gets |
| --- | --- | --- |
| Saved links that opened | 10 of 10 | at least 8 |
| Pages read, of those found | 167 of 202 (83%) | at least 70% |
| First timeline within 30 seconds | 10 of 10 | at least 7 |
| Codex answers and web search, inside the container | work | both work |
| Memory at the peak, with up to six Codex processes | not measured | fits the VPS |

**If page reading fails:** run the same containers on a computer at home and reach them through Tailscale. Phases 1 to 4 do not change. Do not work around publishers' refusals.

### Phase 1. A stable API with sign-in

This is what both interfaces depend on.

**Files:** `Server.kt`, `Main.kt`, `Store.kt`, `Engine.kt`, `View.kt`, new `Auth.kt`, and the paths in `desk.js`.

- **Version.** Move to `/api/v1`. Fields may be added but not renamed or removed. Clients ignore fields they do not know.
- **Sign-in per device.** `parallax-desk pair "Phone"` prints a link and QR code, valid once for ten minutes. The device exchanges it for a random token, and the server stores only its hash. Settings lists devices and can remove them.
  - Browser: `HttpOnly`, `Secure`, `SameSite=Strict` cookie. The `Origin` check stays.
  - Android: the same kind of token in an `Authorization` header.
- **Addresses.** `PARALLAX_BIND` and `PARALLAX_ORIGIN`. The server refuses to start on anything but loopback without an origin, and sign-in is then always on.
- **Safe repeats.** `save` and `ask` accept an ID made by the client, so a retry on a poor connection adds nothing twice.
- **Machine-readable problems.** Keep the English text and add a code and `retryAt`. The page currently finds times inside sentences with a pattern.
- **Status.** `/api/v1/health` says only that the server runs. `/api/v1/status`, behind sign-in, reports Codex signed out, a refused Monid key and overdue jobs. On a VPS nobody sees the terminal.
- **Contract tests.** Save example replies as JSON files. The server tests must produce them, and each client's tests must read them.

**Done when** requests without a token, with a removed device's token, a reused pairing code or another site's `Origin` are refused; the existing `ServerTest` cases pass with only their paths changed; and the PC version starts as before.

### Phase 2. The page on its own

**Files:** `desk/web/`, `desk/web/Dockerfile`, `desk/web/Caddyfile`, `Server.kt`, `desk/parallax`, `check-page.mjs`.

- Move `desk/src/main/resources/web` to `desk/web`. The server serves a folder only when started with `--web`, which `desk/parallax` does.
- Add the `web` image: Caddy, the page files, compression, and the security headers the server sends today.
- Add the pairing screen, the device list and server status. Replace the messages about "this PC".
- Run `check-page.mjs` against both the local version and the containers.

A story reply was 70 to 142 KB in the ten test stories, and 12 to 26 KB compressed. Compression is enough, so partial updates are not needed.

**Done when** `web` can be replaced while a story is being built, without the story noticing.

### Phase 3. Deploy and move

**Files:** `deploy/compose.yaml`, `deploy/README.md`, `Main.kt`, `Store.kt`, `.github/workflows/desk.yml`, `README.md`, `desk/README.md`.

- `deploy/compose.yaml` with `server`, `web` and `tailscale`. Not the root `compose.yaml`, which Pronto generates.
- Containers run as an ordinary user with a read-only filesystem and no extra privileges. Three volumes: stories, Codex sign-in (writable, because it renews itself) and the Monid key (read-only).
- Allow programs to run from the server's temporary folder, or point `org.sqlite.tmpdir` elsewhere. SQLite unpacks its library there, and Docker blocks that by default.
- Add `parallax-desk backup FILE`, using SQLite's `VACUUM INTO`. Run it nightly, keep a copy off the VPS, and test a restore.
- Build the images in GitHub Actions on `desk-v*` tags. Tags starting with `v` would trigger Pronto's deployment.

Moving the stories:

1. Run `desk/parallax autostart off` and stop the desk on the PC.
2. Make a copy with `backup`. Copying only `desk.db` can lose recent changes, because they sit in a second file until SQLite merges them.
3. Restore it on the VPS, start, and compare the number of stories.
4. Keep the PC copy, unused, for two weeks. Two running servers would check every story twice and pass the limits.

**Done when** every story is there, one overdue check has finished, a restart mid-story continues it, a backup restores, and a port scan of the VPS's public address finds no Parallax port.

Then update the README. "Runs on your own PC", "no hosted service" and the data table will no longer be true for this setup.

### Phase 4. Usable on the phone before any app exists

**Files:** `desk/web/manifest.webmanifest`, icons, `desk.js`, and `manifest-src 'self'` in the security headers.

The page already works at 380 pixels wide. A manifest makes it installable on Android and adds Parallax to the share menu. A shared link fills the box and waits for one tap, so another site cannot save stories by opening an address.

Use this for a few weeks. It shows which features the Android app needs.

### Later. The Android app

A new module, `android/client`, in Kotlin and Compose, with its own application ID.

| Need | Approach |
| --- | --- |
| Sign in | Scan the pairing QR code. Keep the token encrypted with a key from Android Keystore |
| Share a link | Send `save` with its own ID. Queue it with WorkManager when offline |
| Live updates | The event stream while the app is open. On return, load again |
| Notifications | Ask the server every few hours with WorkManager. Stories are checked every six hours at most, so push and Google services are not needed |
| Reading offline | Keep the last reply for each story, read-only |
| Shared code | The reply types, moved to a small Kotlin module that both builds use |

It needs no Codex, Monid or page-reading code. Move the seven shared files into `desk/` when the legacy app is retired, not before.

## Tests

Tests are written with the change they cover, and a phase is merged only when its tests and all earlier ones pass. Automated tests make no outside requests, as today.

| Level | Runs | With |
| --- | --- | --- |
| Unit and server | Every pull request | `cd desk && ./gradlew test` |
| Page in a browser | Every pull request | `./gradlew demo` and `check-page.mjs` |
| Containers | Every pull request | `deploy/check.sh`, new: builds both images and starts them with the invented story |
| Real sites and accounts | By hand, on the VPS | `probe` and the lists below |

No workflow runs the desk's tests today. `.github/workflows/desk.yml` is added in phase 1 with the first two levels, and gains the third in phase 2. Docker is not enabled in the WSL distribution used for development, so container tests run in GitHub Actions until it is.

### Phase 0, by hand on the VPS

| # | Test | Expected |
| --- | --- | --- |
| 0.1 | Build the image from a clean clone | Succeeds, and the image contains no key, `auth.json` or `.git` |
| 0.2 | Start it as an ordinary user with a read-only filesystem | SQLite opens a file in the data volume |
| 0.3 | `codex login status` after recreating the container | Still signed in |
| 0.4 | One AI request without tools, and one with web search | Both return an answer that `parseCodex` accepts |
| 0.5 | `probe` with the ten step 0 links | The limits in the phase 0 table |
| 0.6 | Watch `docker stats` during 0.5 | Peak memory recorded, and nothing is stopped for lack of memory |

Record the results in this file, without links or page text.

### Phase 1, automated

**`AuthTest.kt`, new**

- a pairing code works once
- a pairing code stops working after ten minutes
- two devices using one code at the same moment give one device
- a database holds neither codes nor tokens, only their hashes
- a removed device is refused, and its event stream closes
- a browser never receives its token in the reply body
- the cookie is `HttpOnly`, `Secure`, `SameSite=Strict` and has the `__Host-` prefix

**`ServerTest.kt`, added to the existing cases**

- without a token, every path except `/health` and `/pair` answers 401, taken from the list of routes so that a new route cannot be missed
- a cookie with a missing or foreign `Origin` changes nothing
- an `Authorization` header works without an `Origin`, and is refused with a foreign one
- pairing from another website is refused
- a wrong `Host` is refused in both modes
- the server does not start on `0.0.0.0` without `PARALLAX_ORIGIN`
- on loopback without an origin, everything works without sign-in, as today
- `/health` reveals nothing except that the server runs
- the Monid key, tokens and hashes appear in no reply

**`EngineTest.kt` and `StoreTest.kt`, new cases**

- the same text saved twice with one `requestId` gives one story, also after a restart
- the same question sent twice with one `requestId` is asked once and counts as one AI request
- the same text with two IDs gives two stories, as today
- a repeat of a save whose story was deleted does not bring it back
- a database made by the current version opens with every story, job and setting intact. The file is made from the invented story
- a reached limit gives `problemCode` and `retryAt` that match the text

**`ContractTest.kt`, new**

- the desk, story, settings, status and error replies for the invented story equal the files in `desk/contract/`, with times fixed
- removing or renaming a field fails, and adding one asks only for new files

### Phase 2, automated

**`check-page.mjs`**, run twice: against `desk/parallax` mode and through the `web` container over HTTPS

- all existing checks pass in both
- opening a pairing link signs in, and the code disappears from the address bar
- a used or expired link says what to do
- after the device is removed, the page shows the pairing screen instead of an endless error
- a lost connection says the server cannot be reached, and the page recovers by itself when it returns
- status shows Codex signed out and a refused Monid key
- text from other sites still appears as text, never as HTML

**`deploy/check.sh`**

- a change reaches an open event stream through Caddy within two seconds, and the stream survives 60 quiet seconds
- replies are compressed, and the event stream is not held back by it
- the page has the same security headers as today, compared by value
- paths outside the page folder, such as `/../` and `/Caddyfile`, answer 404
- the `server` container cannot be reached from the host
- recreating `web` while a story is being built leaves its job and result untouched

### Phase 3, automated

- a backup taken while stories are being written opens, passes `PRAGMA integrity_check` and has every finished change
- a backup includes changes that are still in the `-wal` file
- `backup` refuses to replace an existing file
- `pair` and `backup` work while the server runs
- killing the `server` container in the middle of a story and starting it again finishes that story once
- both containers run as an ordinary user with a read-only filesystem
- a `desk-v*` tag publishes images, and pull requests publish nothing

### Phase 3, by hand on the VPS

| # | Test | Expected |
| --- | --- | --- |
| 3.1 | Scan the public address from outside the tailnet | No Parallax port. SSH only |
| 3.2 | Open the address from a device outside the tailnet | No connection |
| 3.3 | Compare numbers of stories, sources and questions with the PC copy | Equal |
| 3.4 | Restart the VPS | Everything starts by itself, and overdue stories are checked |
| 3.5 | Restore last night's backup into an empty volume | The same stories |
| 3.6 | Sign Codex out | The page says so. After signing in again, waiting stories continue |
| 3.7 | Save one link each from X, Reddit, Hacker News and a news site | Four complete stories |
| 3.8 | Leave it running for a week | No missed check, no passed limit, stable memory |

### Phase 4

Automated, in `check-page.mjs`: the manifest is valid; a shared link fills the box and saves nothing until the tap; shared text that is not a link is offered as text; the page fits at 380 pixels.

By hand on the phone: install it, share from X, Reddit and a browser, read a story, ask a question, and see the read mark on the PC.

### Later, the Android app

- The replies in `desk/contract/` are read by the app's own tests, including one with an unknown field.
- Unit tests with MockWebServer: sign-in, 401 after removal, a lost reply followed by a retry with the same `requestId`, and a dropped event stream.
- Device tests on Android 10 and 15, as for the legacy app: pairing, sharing, sharing while offline, rotation, dark theme and large text.
- An update from the server appears as one notification, and none appears for a story already read on the PC.

### Must keep working throughout

- `desk/parallax`, `desk/parallax serve 4748`, `autostart` and `probe` behave as today.
- The legacy Android tests pass if any of the seven shared files changes.

## Risks

| Risk | Answer |
| --- | --- |
| Publishers refuse the VPS | Phase 0 measures it before anything else is built |
| Codex signs out, and stories stop quietly | Server status on the page. Sign in again with one command |
| A Codex update changes its options or output | Pinned version. Run the probe before changing it |
| Codex's own sandbox does not start inside Docker | Its tools are already disabled, so it may not matter. Phase 0 shows it |
| Someone gets into the VPS | They get the stories, the Codex sign-in and the Monid key. Only SSH with keys, automatic security updates, and removing both credentials from their accounts |
| The limits are shared with the PC | Only one server runs at a time |

## Sources

- [Codex sign-in](https://learn.chatgpt.com/docs/auth) and [Codex sign-in for automation](https://learn.chatgpt.com/docs/auth/ci-cd-auth). Device sign-in is in beta and must be enabled in ChatGPT's security settings. Read through a summary, so check the wording before phase 0.
- [Tailscale with Docker](https://tailscale.com/docs/solutions/host-private-server-docker)
- Step 0 results, kept outside Git with the stories
