# TypeScript server and separate web client

**29 December 2026 · TypeScript live on the VPS.** The [TypeScript server](../../desk/server/README.md) and standalone web image serve the production desk. Keep the stopped Kotlin fallback during the [stability period](#rehearsal-switch-and-rollback). This plan supersedes the server technology and hosting choices in the [original desk plan](desk.md).

## Goal

Run the API, story engine, readers, provider integrations and administrative commands in TypeScript on Node.js. Remove Java and Gradle from the desk build and runtime after cutover. Keep the browser in HTML, CSS and JavaScript. A future Android client can use the same JSON API. Keep the existing VPS stories, questions, jobs, limits and provider accounts.

Leave the legacy Android app, Pronto, the PC data and the single-owner model alone. Keep the existing local launch commands working through the transition.

## Kotlin baseline before migration

| Already in place | Where |
| --- | --- |
| The page uses only JSON calls and one event stream | `desk.js`, `/api/*` |
| Jobs resume from the last committed step. An interrupted step can repeat an outside call | `Store.kt`, `Engine.kt` |
| Data and key folders can be moved with `XDG_DATA_HOME` and `XDG_CONFIG_HOME` | `Main.kt` |
| Page reading refuses private addresses, including Docker bridge networks | `PublicWeb.kt` |
| Hosted requests require a session for the one configured Google account. The desktop still listens on loopback | `GoogleAuth.kt`, `Server.kt` |
| The server stores the version seen, but `Engine.seen` sends no event to other screens | `Engine.kt` |

| In the way | Where |
| --- | --- |
| The page is packed inside the server | `src/main/resources/web` |
| A retry can duplicate text or a question. A link batch commits one story at a time | `Engine.save`, `Engine.ask`, `Store.add` |
| Messages tell the reader to fix things "on this PC" | `desk.js`, `Codex.kt`, `Monid.kt` |
| The build needs seven files from the Android folder | `desk/build.gradle.kts` |
| Local defaults allow four ordinary and two urgent calls. The VPS must retain its shared serial permit | `Codex.kt` |

## Target

```text
Browser ─┐                     VPS, Docker Compose
         ├─ HTTPS ─ Traefik ─┬─ /          web (static files)
Android ─┘                   └─ /api/*     server (TypeScript on Node.js) ─ stories · Codex · Monid
```

- **Two images.** `web` can be updated without interrupting jobs in `server`.
- **One address.** The page and API share an origin, so there is no CORS, and the event stream can use a cookie.
- **No published application ports.** The existing Traefik instance terminates TLS and routes by hostname and path. The TypeScript server verifies sessions itself, including requests reaching it directly over a Docker network.
- **The PC version still works.** `desk/parallax` serves the page folder itself, on `127.0.0.1`, without sign-in.
- **One worker owns the data.** Keep SQLite, the job queue and the API in one Node process. A separate web image serves public assets. Only the server sees credentials.
- **Build once.** Use strict TypeScript, ES modules, a committed npm lockfile, Node 24, the built-in HTTP server, test runner and SQLite driver. Compile with `tsc` in CI. Ship JavaScript and production dependencies with the pinned Codex binary and matching code mode host. Pin and test runtime upgrades. Keep the existing Kotlin image available for rollback.

## Migration review

| Current owner | Compatibility requirement | Evidence needed before switching |
| --- | --- | --- |
| `Main.kt`, `Store.kt`, `Usage.kt` | Keep XDG paths, SQLite WAL, full synchronous commits, foreign keys, the four tables, bucket names and rolling windows. One reader can inspect committed usage during writes | Read the same Kotlin-created file, including WAL commits. Test boundary timestamps, missing data, settings and concurrent writers. Never initialize a missing ledger during a snapshot |
| `Model.kt`, `View.kt`, `Dates.kt` | Stored Gson JSON differs from public replies. Handle omitted nulls, defaults, sets, enum names, millisecond clocks, date strings, stable IDs and unknown fields. Reject unsafe integers and unsupported job states before writes | Compare fixed-time JSON from both implementations, including provisional timelines, read marks, deleted stories, pending questions and failed jobs. Reopen a TypeScript-written copy in Kotlin |
| `Server.kt`, `GoogleAuth.kt`, `desk.js` | Preserve owner-only Google login, callback URLs, cookies, host and origin rules, request size, response headers and server-sent events. Use a maintained Google token verifier and server-side configuration | Exercise the current browser against both servers on invented data. Verify login failure, cancellation, logout, expiry and stream revocation. Keep public binding disabled until these pass |
| `Engine.kt`, `Analysis.kt` | Preserve all 13 job steps, scheduling, cancellation, progress, retry times, follow checks and answer priority. Keep prompts and output schemas versioned. A quote must resolve to a stored sentence from a usable source | Replay deterministic provider fixtures. Compare timelines, positions, discussion, conflicts, answers and citations. Kill a worker between provider response and commit and verify the ledger and resumed result |
| `Links.kt`, `Readers.kt`, seven plain Kotlin files imported by the Gradle build | Port link keys, X, Reddit, Hacker News, extraction, publication dates, copy detection, pasted text and access limits. Preserve the public address check at connection time and on each redirect, HTTPS policy, timeout, HTML type and 2 MiB decoded size limit | Reuse the Android reader examples as offline fixtures. Cover private and mixed DNS answers, IPv6, changed addresses, redirect loops, paywalls, malformed HTML and cancellation before allowing live reads |
| `Monid.kt`, `Codex.kt` | Retain free-route checks, stop on a charge or key refusal, count each attempt before sending, bound output and isolate CLI environment and scratch files. Pass arguments directly. Separate tool-free answers from topic-only web searches | Fake servers and CLI test refusal, partial output, timeouts, process cleanup, queue cancellation, sign-out and completed web search events. Recheck with real accounts in isolation |
| Launchers, `PhaseZero.kt`, `Probe.kt`, Docker and `deploy/` | Preserve command arguments, report format, volume paths, UID 10001, non-root read-only runtime and resource limits. Keep secrets out of build contexts and logs | Test the candidate with networking disabled and disposable volumes before provider checks. The installed root helper pins its Dockerfile. Its refresh action cannot switch the preview or adopt a new build recipe |

### Sequence and constraints

Port one behavior at a time under `desk/server/`. Keep the current Kotlin build and web client usable as a reference. Generate fixtures from invented data and compare parsed replies and database contents. Do not mirror live writes, run a second scheduler, or send a second provider request to compare results. New features such as retry IDs and device management follow compatibility tests.

SQLite work is synchronous. Keep transactions short, never await a network call inside one, measure API and heartbeat latency under load, and move expensive parsing or database work off the event loop if it stalls. Preserve unknown stored fields on updates. Refuse to run a writer without exclusive ownership. An ordinary lock file or a shell `flock` alone cannot be assumed to coordinate with the JVM file lock. Test actual cross-runtime exclusion on Linux before connecting a new writer to shared storage.

## Decisions

| Question | Choice | Reason |
| --- | --- | --- |
| Who can reach it | Public HTTPS through the existing Traefik instance. Only the owner can sign in with Google | The API can use the ChatGPT plan and read private history. The server checks a single verified Gmail address on every sign-in |
| How AI requests sign in | **A separate `codex login --device-auth` on the VPS, with one Codex process at a time** | Conditional on phase 0. An API key is the recommended choice for automation and is billed per use. Get approval before switching |
| Android | **A new thin client**, installed beside the legacy app | The legacy app does its own searching and AI work on the phone, which the server now does |

Give the VPS its own sign-in. OpenAI warns that concurrent jobs or machines sharing `auth.json` can race when refreshing it. Keep the refreshed file on a writable volume. Never seed it again on restart.

Google authenticates the reader. Codex and Monid have their own credentials. Verify access controls before deployment and retest model access, web search, concurrency, latency and cost if Codex authentication changes.

## Interface details

### API

Every path below starts with `/api/v1`. Bodies are JSON, at most 200,000 bytes as today.

| Request | Purpose | Change from today |
| --- | --- | --- |
| `GET /health` | `{"ok":true}`, without sign-in | New |
| `GET /auth/google`, `GET /auth/google/callback` | Start and complete Google sign-in | Implemented |
| `POST /auth/logout` | Revoke the current browser session | Implemented |
| `GET /status` | Codex, Monid, overdue jobs, server version | New |
| `GET /devices`, `POST /devices/{id}/remove` | List and revoke the owner’s other sessions | Implemented |
| `GET /desk`, `GET /story/{id}`, `GET /settings`, `POST /settings` | As today | Path only |
| `GET /events` | Names the story that changed | Path only |
| `POST /save` | Save links or text | Optional `requestId`, same `saved` array |
| `POST /story/{id}/ask` | Ask a question | Optional `requestId`, returns `{storyId, questionId}` |
| `POST /story/{id}/seen` | Mark the displayed version read | Notify other screens when `seenAt` advances |
| `POST /story/{id}/{refresh,follow,move,text,again,forget,delete,restore}` | As today | Path only |

- An error is `{"error": "English text", "code": "not_signed_in"}`. Codes are part of the contract and the text is not.
- A story and a row gain `problemCode` and `retryAt` beside `problem`.
- Keep current `/api/*` routes and response shapes through migration and rollback. Serve v1 alongside them before updating the page. Retire legacy paths only after old pages and the rollback window have expired.

### Retrying a save or question

- Both clients generate one UUID per submission and reuse it after a lost reply, including offline retries. A deliberate second submission gets a new UUID. Without `requestId` there is no retry guarantee.
- After authentication, look up the ID before checking whether the story still exists. For seven days, replay the original result for the same operation, target and input. A different fingerprint under the same ID returns `409 request_conflict`. Hash the route, target and normalized input, excluding the UUID. Expire records during normal operation.
- Validate the whole batch first. In one SQLite transaction, check the unique request ID, apply all story and job writes or append the question, and store the result. Give the outer transaction control over all link inserts. Wake workers and notify screens only after commit.
- Save the full ordered `saved` array, including every original `new` flag. Undo uses those flags to leave pre-existing stories alone. For `ask`, store both IDs. The page reloads the story and opens the returned question. Replays never recreate deleted stories or forgotten questions.
- This guarantees one committed change per ID within the window. An interrupted worker can repeat a provider call before its result is committed. Count each attempt, including the separate quote check a successful answer may need.

### Sign-in

| Rule | Detail |
| --- | --- |
| Owner | Read exactly one personal Gmail address from a file outside Git. Require a verified email match, without accepting dotted or plus aliases. Ignore identity headers from clients and proxies |
| Google | Authorization code flow with PKCE, one-use browser state lasting ten minutes, and a nonce. The server verifies the signed ID token, issuer, audience and expiry. Request only `openid email` |
| Browser | The callback sets a random 256-bit `__Host-parallax` cookie with `Secure`, `HttpOnly` and `SameSite=Strict`. A separate temporary `SameSite=Lax` cookie binds the callback to the initiating browser |
| Session | Store only a hash in memory for up to 12 hours. Logout and server restart invalidate the session. Keep Google credentials and tokens out of the page, logs and backups |
| Host and origin | Match the configured HTTPS host. Require the exact origin for writes and reject a foreign origin on reads |
| Event stream | Check the session before opening and again before every update or heartbeat |
| Local mode | On loopback without `PARALLAX_ORIGIN`, no sign-in, and today's `Host` and `Origin` rules apply |

For retries, add `request(id PRIMARY KEY, fingerprint, result, at)` if missing. The existing `desk.db` opens unchanged. Sessions live outside SQLite. See the [Google client setup](../../desk/README.md#google-sign-in-on-the-vps).

### Settings of the server

| Variable | Default | Meaning |
| --- | --- | --- |
| `PARALLAX_BIND` | `127.0.0.1` | Address to listen on. The container uses `0.0.0.0` |
| `PARALLAX_ORIGIN` | none | Exact public HTTPS origin, e.g. `https://desk.example.com`. Enables mandatory Google authentication |
| `XDG_DATA_HOME`, `XDG_CONFIG_HOME` | as today | Stories and private configuration including `parallax/google/owner-email`, `parallax/google/client.json` and the Monid key |
| `CODEX_HOME` | `~/.codex` | Persistent sign-in dedicated to this server |
| `PARALLAX_CODEX_SERIAL` | `0` on PC, `1` in Docker | Both queues share one permit when enabled. Keep it enabled for VPS plan sign-in |

## Order of work

Each milestone can merge independently with its tests. Phase 0 describes the Kotlin baseline. The remaining live checks gate promotion of the TypeScript server. Offline development can proceed while waiting for quota and natural credential renewal.

### Phase 0. Can the VPS run the desk reliably?

Run the [Phase 0 checks](../../desk/PHASE0.md) with `desk/phase0.sh`. `PhaseZero.kt` runs the manual diagnostics separately from the unchanged sequential `probe`. The existing PC defaults still apply.

Measure page access, sign-in over time, capacity and account limits before committing to the VPS.

1. The reference image in `desk/Dockerfile` uses these steps. Build with a JDK, run on a slim JRE, and add a pinned Codex CLI (0.180.0 is the version in use). The build context is the repository root, because of the seven Android files. The ignore file admits only those and `desk/`. Provide a writable temporary directory for the SQLite native library and Codex scratch files on the read-only image.
2. Sign in on the VPS and add the Monid key. For plan sign-in, serialize all `codex exec` calls across both queues, including web search. Acquire the shared permit before counting the call and starting its timeout. Release it only after the process exits.
3. Sum the independent VPS ledgers for preview, worker and host diagnostics before and after live requests. Include active calls from any other installation using the same accounts if known. Report VPS-only totals separately.
4. Run `probe` with the same ten links as step 0. It measures one story at a time. Run the separate load and sign-in tests below with the intended production settings.

| Check | PC, 26 December | Continue if the VPS gets |
| --- | --- | --- |
| Saved links that opened | 10 of 10 | at least 8 |
| Pages read, of those found | 167 of 202 (83%) | at least 70% |
| First timeline within 30 seconds | 10 of 10 | at least 7 |
| Codex answers and web search, inside the container | work | both work |
| Sign-in across renewal and container recreation | not measured | a real request succeeds after each, without another login |
| Four stories and two urgent requests submitted together | not measured | all finish within the VPS resource budget, with no out-of-memory kill or lost work |
| Calls across active installations | counted locally | combined usage stays within every rolling limit |

**If page reading, sign-in or performance fails**, keep the existing preview running. Investigate the failing check on the isolated worker. Repeat the checks with the chosen configuration. An unobserved renewal stays pending. Do not work around publishers’ refusals.

### Phase 1. Replace the server in TypeScript

1. **Read-only diagnostics and HTTP.** Add the Node build, tests and CI. Implement `phase0 snapshot` and loopback-only health and settings reads from an existing ledger. Compare against Kotlin, including a live WAL. Reject hosted mode and all writes at this stage.
2. **Story reads and contracts.** Generate invented story and job fixtures from the reference implementation. Port the data model, validation, desk rows and story views. Exercise the current and v1 GET routes with fixed clocks. Keep every provider off.
3. **Authentication and events.** Port the Google flow and local access rules, session expiry, headers and event stream. Test both modes with a stub identity service. Add device revocation. Keep the candidate off public routes.
4. **Writes and scheduling.** Implement exclusive ownership, migration checks, transactional usage reservations, saves, questions, read marks, undo, purging, settings and the resumable engine. Drive it with fake services. Test cancellation, interrupted commits and competing processes.
5. **Readers and analysis.** Replace the seven Android imports and the Kotlin analysis functions using the fixtures and safety tests in the review. Preserve article, social and pasted-text behavior and verify citation provenance.
6. **Providers and operational commands.** Add Monid and Codex, serial execution across both queues, retry accounting, status, probe, load, recovery and backup commands. Rehearse parity against an isolated copy. Confirm restart, resource use and real renewal on the candidate before switching.
7. **Versioned API.** Complete the changes below on the TypeScript server. Keep the page on the existing API until the matching web release is ready.

#### API changes after parity

- **Version.** Add `/api/v1` handlers. Fields may be added but not renamed or removed. Clients ignore unknown fields.
- **One Google account.** Keep the server-side owner check on every sign-in. Extend session management so the owner can see and revoke other sessions in Settings.
- **Addresses.** `PARALLAX_BIND` and `PARALLAX_ORIGIN`. The server refuses to start on anything but loopback without an origin, and sign-in is then always on.
- **Safe repeats.** Implement the transaction and client retry rules above. Update `desk.js` to consume the new `ask` reply.
- **Read marks.** Keep the existing server clock and monotonic `seenAt`. Emit `changed(id)` after a committed advance. Other screens reload through `/events`. Older or repeated marks must not cause an event loop.
- **Machine-readable problems.** Keep the English text and add a code and `retryAt`. The page currently finds times inside sentences with a pattern.
- **Status.** `/api/v1/health` says only that the server runs. `/api/v1/status`, behind sign-in, reports Codex signed out, a refused Monid key and overdue jobs. On a VPS nobody sees the terminal.
- **Contract tests.** Save example replies as JSON files. The server tests must produce them, and each client's tests must read them.

**Done when** protected routes reject missing and revoked tokens, sign-in state works only once, and foreign origins are refused. The reference behavior passes in TypeScript, the current page still works and the local launcher starts as before.

### Phase 2. The page on its own

**Files:** `desk/web/`, `desk/web/Dockerfile`, `desk/server/`, `desk/parallax`, `check-page.mjs`.

- Make `desk/web` the source for the web image. Keep the Kotlin build and its Docker allowlist working from the same assets until retirement. The server serves a folder only when started with `--web`, which `desk/parallax` does.
- Serve static files from the web image. Configure compression and security headers at the proxy, leaving event streams unbuffered.
- Keep the sign-in page and sign-out action. Add the session list and server status. Replace messages about “this PC”.
- Run `check-page.mjs` against both the local version and the containers. Accept an HTTPS base URL and use two independent browser sessions for synchronization checks.

A story reply was 70 to 142 KB in the ten test stories, and 12 to 26 KB compressed. Compression is enough, so partial updates are not needed.

**Done when** `web` can be replaced while a story is being built, without the story noticing.

### Phase 3. Deploy and move

**Files:** `deploy/compose.yaml`, `deploy/README.md`, `desk/server/`, `.github/workflows/desk.yml`, `README.md`, `desk/README.md`.

- Create `deploy/compose.yaml` with `server` and `web`. Leave the root Compose file to Pronto. Use the VPS’s existing Traefik instance and certificate resolver.
- Run both containers as ordinary users with read-only root filesystems and no extra privileges. Only `server` receives the writable stories and Codex volumes and read-only Monid and Google configuration.
- Route the exact hostname over HTTPS. Send `/api/*` to the server without stripping the prefix and the remaining requests to the static site. Preserve Host and Origin. Keep provider egress. Rate-limit sign-in, redact callback queries and cookies from logs, and keep application ports off the host.
- Keep the writable temporary directory tested in phase 0. Verify private CLI scratch space and writable SQLite sidecars in the data volume.
- Schedule `parallax-desk backup FILE` using SQLite’s `VACUUM INTO`. Keep daily snapshots on the VPS and test a restore in an isolated volume. The owner has deferred off-site storage. Treat snapshots as private.
- Add `parallax-desk restore FILE` for an empty data directory with the server stopped. Take `desk.lock`, check integrity on a staged copy before making it live. Fail closed if any step fails. Preserve stories, jobs, usage, settings and retry records. Account for provider calls since the snapshot before resuming jobs. Sign in with Google again after starting the server.
- Build the images in GitHub Actions on `desk-v*` tags. Tags starting with `v` would trigger Pronto's deployment.

#### Rehearsal, switch and rollback

1. Build immutable server and web images in CI. Test restore, authentication, the original page, new API, limits and crash recovery against disposable data. Repeat the Phase 0 workload on the TypeScript image within the provider budget. Record sample differences and compare latency, peak memory and concurrency with Kotlin. Keep the running preview on its existing image.
2. Use a separate reviewed deployment command for promotion. The passwordless refresh only rebuilds the isolated worker using the runtime selected by the administrator. Preserve the previous image digests, routes, launch configuration and persistent volumes. Confirm a tested rollback and healthy candidate before draining writes.
3. Drain pending requests and stop the old scheduler. Take a final consistent SQLite backup including WAL, verify integrity and compare row counts, job steps, questions and recent usage. Preserve the latest Codex login on its dedicated volume. Transfer exclusive ownership and route the compatible API first. Require fresh Google sign-in. Switch the web image once the API is healthy.
4. Check HTTPS, anonymous rejection, owner access, saved stories, search, event delivery, job resumption and usage before resuming normal traffic. If any check fails, stop the candidate, preserve its database and ledger, and return routing to the pinned Kotlin image with the latest compatible database. If validation fails, keep writes paused and reconcile post-backup writes and usage before any restore. Never silently discard new work or reset the counters.
5. After a week of stable operation and a successful restore drill, retire the desk JVM sources, Gradle wrapper, Android source imports and JRE image stages. Update local launchers, CI, restricted helper installation, diagnostics, documentation and README prerequisites together. Leave Android’s build intact. Keep the rollback artifact and tested snapshots under the backup retention policy.

**Done when** the desk builds, tests and runs without Java or Gradle, the owner can sign in over HTTPS, existing data and work survive a restart, the browser checks pass and a rollback drill preserves writes and usage.

### Phase 4. Usable on the phone before any app exists

**Files:** `desk/web/manifest.webmanifest`, icons, `desk.js`, and `manifest-src 'self'` in the security headers.

The page already works at 380 pixels wide. A manifest makes it installable on Android and adds Parallax to the share menu. A shared link fills the box and waits for one tap, so another site cannot save stories by opening an address.

Use this for a few weeks. It shows which features the Android app needs.

### Later. The Android app

A new module, `android/client`, in Kotlin and Compose, with its own application ID.

| Need | Approach |
| --- | --- |
| Sign in | Use Google with a dedicated Android client ID. The server verifies the Android audience and enforces the same owner check before issuing an app session |
| Share a link | Persist the submission and UUID together in WorkManager. Retry with the same ID for up to seven days, then ask before resubmitting |
| Live updates | The event stream while the app is open. On return, load again |
| Notifications | Ask the server every few hours with WorkManager. Stories are checked every six hours at most, so push and Google services are not needed |
| Reading offline | Keep the last reply for each story, read-only |
| Shared contract | Versioned JSON examples and schema checked by TypeScript and Kotlin tests |

It needs no Codex, Monid or page-reading code. Its build is independent of the server.

## Tests

Tests are written with the change they cover, and a phase is merged only when its tests and all earlier ones pass. Automated tests make no outside requests, as today.

| Level | Runs | With |
| --- | --- | --- |
| TypeScript | Each migration change | `cd desk/server && npm ci && npm test` |
| Reference | During migration | `cd desk && ./gradlew test installDist readContract` then `cd server && npm run test:reference` |
| Page in a browser | At API parity and on web changes | Run `check-page.mjs` against each implementation with the same invented story |
| Containers | On image and deployment changes | Build with no private files and run the offline checks. Add `deploy/check.sh` for both images in Phase 2 |
| Real sites and accounts | On the isolated VPS worker within budget | `probe` and the lists below |

Keep the existing `desk-phase0.yml` for the Kotlin baseline. Add `desk.yml` for TypeScript with read-only repository permissions. Run the cross-runtime comparison until retiring Kotlin, then retain the fixtures and assertions. Real accounts stay off CI.

### Phase 0, automated

**`CodexTest.kt`**

- with a fake CLI and serialization enabled, ordinary and urgent requests never overlap. Cancelling a queued call consumes no quota. Failure or cancellation releases the permit once the process exits

### Phase 0, by hand on the VPS

| # | Test | Expected |
| --- | --- | --- |
| 0.1 | Build the image from a clean clone | Succeeds, and the image contains no key, `auth.json` or `.git` |
| 0.2 | Start it as an ordinary user with a read-only filesystem | SQLite opens a file in the data volume |
| 0.3 | `codex login status` after recreating the container | Still signed in |
| 0.4 | One AI request without tools, and one with web search | Both return an answer that `parseCodex` accepts |
| 0.5 | `probe` with the ten step 0 links | The limits in the phase 0 table |
| 0.6 | Submit four stories and two urgent requests together, separately from `probe` | Record peak memory, CPU, queue delay, end-to-end latency and maximum simultaneous CLI processes. All six finish. Plan sign-in allows one active process |
| 0.7 | Interrupt the loaded server and restart it with the same volumes | Pending work resumes, committed results remain unique, repeated provider attempts count against usage |
| 0.8 | Run periodic real requests through a normal credential renewal, then recreate the container and repeat | Authentication continues without manual login. Confirm renewal without recording secrets. A fresh login alone cannot pass this check |
| 0.9 | Compare usage before and after the run across active installations | Combined minute, hour and day totals respect the applicable limits. Include AI calls, searches, rendered pages and social requests |

Record configuration, resource limits, timings, usage totals and outcomes in this file. Omit links, page text and credentials. Compare latency under the selected concurrency policy with the sequential baseline.

### Phase 0 results

28 December 2026 · [Initial VPS test revision](https://github.com/andrepaim/parallax/commit/099a7f3cd76becdc5b9610c556985ba57e272a00). The outstanding [live checks](#live-vps-measurements-28-december-2026) apply before cutover. These results describe the Kotlin server only.

| Check | Observed |
| --- | --- |
| Image and offline startup | [GitHub Actions](https://github.com/andrepaim/parallax/actions/runs/52291514063) built the JRE image, ran the desk tests and checked startup with a read-only root and no network. A disposable test value verified the private Monid configuration mount |
| Initial VPS test environment | Docker Manager skipped the Compose build. Used a temporary Temurin 21 JDK container on the VPS with the same source revision, UID 10001, 1.5 CPUs, 3 GiB memory, read-only root, writable tmpfs, no capabilities or published ports |
| VPS full checkout | Gradle 8.13 built the distribution in 78 s including 76 tests across eight suites. Zero failures, errors or skips. The tests include simulated CLI contention and an interrupted four-story, two-question run with local fixtures |
| Final VPS image | Built `parallax-desk:phase0` from [37a02fa](https://github.com/andrepaim/parallax/commit/37a02fa9427632213c7710008df6991ab01a051e) on the VPS. All 19 build steps finished in 667 s, including Gradle tests, CLI checksum verification and image export |
| VPS runtime check | The final JRE image passed `phase0 check` with the network disabled and a read-only root. The non-root process wrote and reopened SQLite, confirmed serial mode and ran Codex CLI 0.180.0. The separate login container reached device authorization |
| Direct publisher access | 9 of 10 new public articles opened, one needed pasted text. Successful reads took 110 to 5,736 ms, median 1,375 ms. This sample differs from the PC baseline and uses no search or remote rendering |
| Resource usage | Whole VPS build, test and read container peaked at 1.87 GiB and used 117.1 CPU seconds. This includes compilation and tmpfs. The live test measurements below exclude the build |
| Usage | The isolated run used zero AI, search, rendered-page and social calls. The PC desk was active during this early check |
| Bundled preview | Traefik served a trusted certificate. The owner confirmed Google sign-in. Anonymous desk, settings and event requests returned 401. After the Monid setup and restart, the missing-key warning cleared in the startup log. The preview has its own usage ledger |
| Live AI answers | The owner confirmed that the VPS preview returned answers after resolving the AI error |
| VPS follow-up | The full checkout passed 86 tests in nine suites on JDK 21. [Docker CI](https://github.com/andrepaim/parallax/actions/runs/52314939162) verified the usage snapshot against a running isolated desk. The replacement article sample opened 9 of 10 again, with successful reads taking 121 to 6,263 ms (median 1,165 ms). Direct reads used no provider accounts. The same preview container stayed up and anonymous desk, settings and events requests returned 401 |
| Isolated load with local fixtures | With a 1.5 CPU and 3 GiB limit, the JVM finished two urgent answers in 248 and 251 ms and four stories in 452 to 454 ms. GNU time recorded 104,976 KiB peak RSS and 1.47 CPU seconds including JVM startup. The simulated ledger held 16 AI, 8 search and 4 social calls, unchanged on replay. These timings exclude live services and the Codex CLI |
| Forced JVM restart with local fixtures | Killed a separate worker during its second urgent request. The first answer survived unchanged. All six tasks finished after restart with three attempts for two answers. Reopening the completed run made no further requests. The [checks](../../desk/PHASE0.md) now include separate provider searches and a read-only preview usage report |
| Restricted VPS checks | The [installed helper](../../desk/PHASE0.md#restricted-vps-access) passed its offline runtime check. Two fresh status containers read the isolated ChatGPT sign-in across a separate runtime check. The preview stayed up with anonymous API access rejected. The subsequent live checks used new containers with the same test volumes |

### Live VPS measurements, 28 December 2026

The test worker ran with 1.5 CPUs, 3 GiB of memory, a read-only root and serial Codex access. The bundled preview remained online. Only the isolated worker received the updated image.

| Check | Observed |
| --- | --- |
| Monid and Codex | Monid returned a usable search result. A new container returned a structured Codex answer without tools. The initial image failed two web checks because the CLI lacked its code mode host |
| Sequential probe, original image | All 10 replacement articles opened. The desk read 109 of 136 discovered pages (80.1%). Nine timelines appeared within 30 seconds. Median time to the first timeline was 22.5 s and median completion time was 141 s, using the probe’s rounded seconds. Peak memory was 443.2 MiB, CPU time 46.5 s, no OOM kills. The probe used 78 AI requests, 37 searches, 16 rendered pages and 19 social calls |
| Scope | The sample used ten articles instead of the original mixed social and article inputs. It met the three numerical targets for this sample. Codex web search was unavailable during the probe, so the source count excludes that additional coverage |
| Web search fix | With the same CLI on the VPS, the standalone binary returned no search events or pages. Adding the matching code mode host produced completed searches and six pages. The [corrected image](https://github.com/andrepaim/parallax/commit/0eefb4993efd799d7236feefa0fcbb7256e4eca7) passed the offline runtime check and a real web search after recreation, without a new login |
| Concurrent load, corrected image | Both urgent answers finished in 4.006 and 8.040 s. In input order, the four stories took 548.418, 523.797, 555.954 and 551.471 s. Total wall time was 557.44 s. The first four sequential stories had taken about 498 s in total, with no urgent questions and without working Codex web search |
| Load resources | Peak memory was 250.0 MiB, CPU time 33.84 s, peak sampled CPU 54.75% and zero OOM kills. Across 881 samples the maximum was one active CLI process. All 50 processes were observed. Median queue delay was 60.031 s and maximum delay was 112.184 s |
| Load usage and replay | The load used 50 AI requests, 17 searches, seven rendered pages and seven social calls. Reopening the completed run returned all six results within 40 ms of starting the engine. All four usage counts stayed unchanged |
| Interrupted run, partial | In a separate run, the worker was killed during the second answer. After restart, the saved answer appeared in 9 ms and the retried answer finished in 4.255 s. The ledger counted three answer attempts. A story task started before the test was stopped again to reserve capacity for the preview |
| VPS usage at 16:51 UTC | In the preceding 24 hours the test worker counted 136 AI requests and the preview counted 38. Three additional host diagnostics brought the VPS total to 177 of 200. VPS totals also included 84 of 200 searches, 28 rendered pages and 32 social calls. Each installation enforces its own limits independently |

**Still pending.** When enough capacity is available, resume the same `recovery` run on the same image, check that all four stories finish and repeat it to verify unique results and unchanged usage. Verify a live request through natural credential renewal and again after recreation. The replacement article sample and VPS-only totals leave the original mixed-link comparison and combined usage across hosts unverified.

### Phase 1, automated

**TypeScript authentication tests derived from `GoogleAuthTest.kt`**

- only the verified owner can sign in. Another account, aliases and a missing or unverified email fail
- a missing or mismatched browser cookie, expired or repeated state, or incorrect nonce cannot create a session
- require a signed Google ID token for this client and reject redirects from the token endpoint
- a missing owner, multiple addresses, missing credentials or unregistered callback blocks startup
- signed-out or expired sessions cannot access data or receive further events
- a browser never receives its token in the reply body
- the cookie is `HttpOnly`, `Secure`, `SameSite=Strict` and has the `__Host-` prefix

**TypeScript HTTP tests derived from `ServerTest.kt`**

- all data routes and the event stream require a session. Only static files, the Google login and callback, and the planned minimal health check are public
- a cookie with a missing or foreign `Origin` changes nothing
- forged identity headers and arbitrary bearer tokens grant no access
- a wrong `Host` is refused in both modes
- the server does not start on `0.0.0.0` without `PARALLAX_ORIGIN`
- on loopback without an origin, everything works without sign-in, as today
- `/health` reveals nothing except that the server runs
- keep provider credentials, hashes and session tokens out of response bodies

**TypeScript engine and SQLite tests**

- the same text saved twice with one `requestId` gives one story, also after a restart
- concurrent retries after a lost reply return the same story and question IDs. One question starts one answer workflow, with the optional quote check counted separately
- a batch with a new link and an existing link replays the same ordered IDs and `new` flags. Undo removes only the new story
- interrupt a batch before commit and check that no partial stories, jobs or request record remain. Retry after commit and restart without repeating writes
- reuse an ID with a different route, story or input and expect `409 request_conflict`. Verify expiry after seven days with a controlled clock
- the same text with two IDs gives two stories, as today
- replay after deletion or forgetting a question returns the original result without restoring anything
- a newer read mark emits one story event after commit. Equal and older marks emit none and leave the newer mark intact
- a database made by the current version opens with every story, job and setting intact. The file is made from the invented story
- a reached limit gives `problemCode` and `retryAt` that match the text

**TypeScript contract tests**

- the desk, story, save, ask, settings, status and error replies for the invented story equal the files in `desk/contract/`, with times fixed
- removing or renaming a field fails, and adding one asks only for new files

### Phase 2, automated

**`check-page.mjs`**, run twice: against `desk/parallax` mode and through the `web` container over HTTPS

- all existing checks pass in both
- the sign-in page opens Google and returns to the desk after successful authentication
- canceled and refused sign-ins give a retry link without revealing the allowed address
- logout or session expiry returns the reader to sign-in
- a lost connection says the server cannot be reached, and the page recovers by itself when it returns
- status shows Codex signed out and a refused Monid key
- text from other sites still appears as text, never as HTML
- drop the first save and ask replies after commit. The browser retries with the original IDs, offers the correct Undo and opens the question once
- with the desk visible on the PC, read an updated story in a second session. Its unread badge clears over the event stream within two seconds without polling. A stale tab cannot reverse the mark

**`deploy/check.sh`**

- a change reaches an open event stream through Traefik within two seconds, and the stream survives 60 quiet seconds
- replies are compressed, and the event stream is not held back by it
- the page has the same security headers as today, compared by value
- paths outside the page folder, such as `/../` and `/.env`, answer 404
- inspect the container port bindings and verify `server` publishes none. Check that an unrelated container on a separate network cannot reach it and that a direct request to `/api/v1/desk` with the correct host and no token returns 401. The Docker host can reach bridge addresses
- recreating `web` while a story is being built leaves its job and result untouched

### Phase 3, automated

- a backup taken while stories are being written opens, passes `PRAGMA integrity_check` and contains every change committed before the snapshot began
- a backup includes changes that are still in the `-wal` file
- `backup` refuses to replace an existing file
- `backup` works while the server runs
- killing the `server` container in the middle of a story and starting it again produces one committed result. Simulate a crash after a provider responds but before commit and account for the repeated call
- sign in, take a backup, then sign out. Restore the backup and verify the old session fails and a fresh Google sign-in succeeds
- a corrupt snapshot leaves the destination unused. Restore refuses a running server or an existing database
- `server` and `web` run as ordinary users with read-only root filesystems
- a `desk-v*` tag publishes images, and pull requests publish nothing

### Phase 3, by hand on the VPS

| # | Test | Expected |
| --- | --- | --- |
| 3.1 | Visit the public hostname and check the backend port externally | Trusted HTTPS works and the backend port is unreachable |
| 3.2 | Try an anonymous request and a second Google account | Both are denied access to data and events. Only the verified owner gets a session |
| 3.3 | Compare stories, sources, questions, jobs and recent usage with the final preview snapshot | Equal |
| 3.4 | Restart the VPS | Same HTTPS address, fresh Google sign-in, existing stories intact and overdue jobs resume |
| 3.5 | Restore last night’s backup into an empty volume with live jobs stopped | Story, source and question counts match the snapshot. Old credentials fail. Sign in again before use |
| 3.6 | Sign Codex out | The page says so. After signing in again, waiting stories continue |
| 3.7 | Save one link each from X, Reddit, Hacker News and a news site | Four complete stories |
| 3.8 | Leave it running for a week | No missed check, no exceeded limit, stable memory and no unexpected sign-out |

### Phase 4

In `check-page.mjs`, verify the manifest and the 380 pixel layout. A shared link fills the box and saves nothing until the tap. Offer other shared text as text.

By hand on the phone: install it, share from X, Reddit and a browser, read a story, ask a question, and see the read mark on the PC.

### Later, the Android app

- The replies in `desk/contract/` are read by the app's own tests, including one with an unknown field.
- Unit tests with MockWebServer: sign-in, 401 after removal, a lost reply followed by a retry with the same `requestId` across a process restart, confirmation after the retry window, and a dropped event stream.
- Device tests on Android 10 and 15, as for the legacy app: Google sign-in, sharing, sharing while offline, rotation, dark theme and large text.
- An update from the server appears as one notification, and none appears for a story already read on the PC.

### Must keep working throughout

- `desk/parallax`, `desk/parallax serve 4748`, `autostart` and `probe` behave as today.
- The legacy Android tests pass if any of the seven shared files changes.

## Risks

| Risk | Answer |
| --- | --- |
| Publishers refuse the VPS | Phase 0 measures it before anything else is built |
| Concurrent Codex jobs race during sign-in renewal | Serialize plan-authenticated calls. Test renewal in phase 0 and surface sign-out in server status |
| Restoring a backup could authorize a former session | Keep sessions in memory and Google configuration outside the backup |
| A Codex update changes its options or output | Pinned version. Run the probe before changing it |
| Codex's own sandbox does not start inside Docker | Its tools are already disabled, so it may not matter. Phase 0 shows it |
| VPS compromise | Restrict SSH access, keep the system patched, revoke sessions and rotate Google, Codex and Monid credentials |
| Independent ledgers can hide combined usage | Sum preview, test and diagnostic calls for each rolling window before allowing a new live workload |

## Sources

- [Node release schedule](https://nodejs.org/en/about/previous-releases) and [Node 24 SQLite API](https://nodejs.org/download/release/latest-v24.x/docs/api/sqlite.html)

- [Codex sign-in](https://learn.chatgpt.com/docs/auth) and [Codex authentication for automation](https://learn.chatgpt.com/docs/auth/ci-cd-auth). Device sign-in is in beta and must be enabled in ChatGPT’s security settings. The automation guide covers token renewal and concurrent jobs.
- [Google OpenID Connect](https://developers.google.com/identity/openid-connect/openid-connect), [ID token verification](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) and [Traefik Docker routing](https://doc.traefik.io/traefik/reference/routing-configuration/other-providers/docker/)
- [Docker bridge networking and published ports](https://docs.docker.com/engine/network/port-publishing/)
- Step 0 results, kept outside Git with the stories


### TypeScript candidate measurements, 28 December 2026

On the VPS host with a fresh test database, the TypeScript reader opened 9 of the 10 replacement articles directly. Successful reads took 59 to 13,447 ms with a median of 1,258 ms. This used no provider accounts. Both browser implementations passed the invented-story suite locally. The standalone page also passed a two-session read-mark test and repeated saves and questions after a lost response. A simulated phone viewport and a shared URL do not verify installation on an Android device.

Verify the sequential workload, compare saved stories and run the [VPS restore drill](../../deploy/README.md#local-backups-and-restore-drill) before cutover. Verify owner sign-in on the new server during the switch. The [restricted worker refresh](../../desk/PHASE0.md#keep-the-restricted-refresh-on-typescript) defaults to Kotlin until an administrator selects TypeScript. Keep the existing service and fallback until the [switch criteria](#rehearsal-switch-and-rollback) are met.


The first Node rehearsal used the separate VPS test volumes. It opened 9 of 10 articles directly (56 to 5,390 ms, median 1,348 ms), passed Monid search and found the stored Codex login. Structured output and web search both failed in the container. The same CLI version returned a valid structured answer on the host. Inspection of the first candidate image found no system CA bundle. The replacement must pass both live checks before running the larger workloads. Neither a saved login nor a successful offline check verifies connectivity.

#### Second candidate on the VPS

The [second release candidate](https://github.com/andrepaim/parallax/actions/runs/52365103810) passed the restricted refresh from main at `b103a22`. The isolated non-root worker reopened SQLite, verified the system CA bundle and both Codex binaries, and reported an existing ChatGPT login. The preview stayed online with trusted HTTPS and rejected anonymous API requests.

The replacement article sample opened 9 of 10 directly in the container. Successful reads took 68 to 7,286 ms (median 386 ms). The run peaked at 64.5 MiB with 1.02 CPU seconds and no OOM kills. The same article remained unavailable.

At 19:26 UTC the preceding 24 hours contained 138 AI attempts on the worker, 62 on the preview and four in host diagnostics. The former local AI check held diagnostics at 204 of 200. The three ledgers enforce limits independently. Search, rendered-page and social totals were 101, 31 and 41. The live AI and web checks were held. The daily AI cap was subsequently removed. The [VPS usage report](../../desk/PHASE0.md#report-shared-ai-usage-on-the-vps) continues counting all attempts.

The second candidate passed both a structured Codex answer and a completed web search in fresh containers at 21:19 UTC. The account stayed signed in. This did not establish natural credential renewal.

#### TypeScript load, recovery and third candidate

The isolated VPS worker kept the same ten replacement articles, serial Codex queue, 1.5 CPUs and 3 GiB memory allowance. The public preview continued serving requests.

| Load measurement | Kotlin reference | TypeScript RC2 |
| --- | --- | --- |
| First and second urgent answers | 4.006 and 8.040 s | 3.858 and 8.686 s |
| Four stories in input order | 548.418, 523.797, 555.954, 551.471 s | 606.789, 556.635, 587.239, 545.195 s |
| Wall time | 557.44 s | 607.78 s |
| Peak memory and CPU time | 250.0 MiB, 33.84 s | 269.6 MiB, 28.76 s |
| Peak sampled CPU and OOM kills | 54.75%, zero | 29.88%, zero |
| Median and maximum queue delay | 60.031 and 112.184 s | 24.427 and 75.931 s |
| Maximum simultaneous Codex processes | One in 881 samples | One in 937 samples |
| AI, search, rendered page and social attempts | 50, 17, 7, 7 | 55, 20, 8, 7 |

TypeScript took about 9% longer overall in this run and made five more AI requests. Live search and model responses vary between runs. All six results returned within 8 ms of replay with unchanged usage.

The [third release candidate](https://github.com/andrepaim/parallax/actions/runs/52389527376) passed the restricted worker refresh at `c92706a`. The server and web image digests matched the release logs and passed Compose validation. The worker passed the structured answer and web search checks with the existing login in fresh containers. Combined VPS usage rose from 271 to 273 AI attempts in 24 hours. Reopening the RC2 workload on RC3 returned all six results within 10 ms and made no further calls.

For RC3 recovery, the helper interrupted the labeled recovery container after the first answer committed and while the second was running. The ledger counted both attempts. On restart the saved answer returned in 2 ms and the retried answer finished in 3.825 s. The four stories took 498.608, 525.501, 509.202 and 491.069 s in input order after restart. Replay returned all six results within 11 ms with unchanged counts.

Including the interruption, the worker counted 47 AI attempts, 12 searches, 12 rendered pages and seven social calls. Its own AI ledger rose from 197 to 244 without stalling at 200. The resumed run used 272.8 MiB peak memory and 22.24 CPU seconds with no OOM kills. Across 829 samples, maximum Codex concurrency was one. Median queue delay was 27.902 s and the maximum was 59.087 s.

#### Sequential test and timeline fix

The RC3 worker opened all 10 replacement articles and read 145 of 203 additional pages (71.4%). Both access targets passed. Only three timelines reached three entries within 30 seconds, below the target of seven. The median first timeline took 33.593 s and the median completion took 193.878 s. The Kotlin baseline had nine early timelines and a 22.5 s median, though it lacked working Codex web search during its sequential run.

The RC3 sample used 118 AI attempts, 42 searches, 16 rendered pages and 18 social calls. Peak memory was 288.6 MiB, CPU time was 48.87 s and there were zero OOM kills. The public preview stayed online. At 22:14 UTC the worker, preview and host together recorded 438 AI attempts, 178 searches, 67 rendered pages and 77 social calls in 24 hours.

[PR #41](https://github.com/andrepaim/parallax/pull/41) changed the worker to commit completed pages as they arrive. Previously TypeScript waited for the full batch or its 18-second deadline. An offline regression test holds one page open and checks that the provisional timeline appears, reader actions survive and a restarted worker fetches only the unfinished page.

The [fourth candidate](https://github.com/andrepaim/parallax/actions/runs/52396663836) passed the restricted refresh at `ff4f03f`. Structured output and web search worked after recreation without a new login. Both completed datasets replayed with unchanged counters. The previous run used 42 searches and only 22 remained across the two Monid ledgers at the time of the refresh.

#### RC4 sequential run, 29 December 2026

From 00:40 to 01:15 UTC the isolated worker used the same replacement articles with 1.5 CPUs, 3 GiB and serialized Codex requests. The preview stayed online.

| Check | Goal | RC3 | RC4 |
| --- | --- | --- | --- |
| Articles opened | At least 8 of 10 | 10 | 10 |
| Additional pages read | At least 70% | 145 of 203 (71.4%) | 147 of 202 (72.8%) |
| Three timeline entries within 30 seconds | At least 7 of 10 | 3 | 10 |
| Median time to three entries | Measured | 33.593 s | 20.666 s |
| Median completion | Measured | 193.878 s | 206.657 s |

All three targets passed. The slowest provisional timeline took 26.989 s. Full processing took longer on this run, with peak memory of 412.5 MiB, 60.46 CPU seconds and zero OOM kills. The sample covers public articles. The original mixed-link comparison remains unverified.

The owner waived the combined search budget for this rehearsal. The two independent search ledgers rose from 187 to 231 combined searches in 24 hours, above the local target of 200. The worker counted 174 and the preview 57. No provider settings changed. This run used 122 AI attempts, 44 searches, 12 rendered pages and 19 social calls.

[The restore drill](https://github.com/andrepaim/parallax/pull/43) passed on disposable volumes. [Rollback and sign-in tests](https://github.com/andrepaim/parallax/pull/44) verified saved questions, pending jobs, usage and rejection of stale sessions with a simulated Google exchange. Record the production-volume comparison and owner login separately.

#### RC5 production backup and restore rehearsal, 29 December 2026

The [RC5 release](https://github.com/andrepaim/parallax/actions/runs/52497739286) includes the mobile theme fix. The published web image matched the reviewed HTML, manifest, CSS and JavaScript byte for byte.

At 10:42 UTC the [restricted deployment check](https://github.com/andrepaim/parallax/actions/runs/52503403019) passed from GitHub Actions on `207b9c4`. The [VPS restore drill](https://github.com/andrepaim/parallax/actions/runs/52503461674) then pulled the pinned images, took a snapshot of the live database through a read-only mount and restored it into an isolated volume. Every application row matched the snapshot. The daily local backup service passed its health check. The snapshot stays on this VPS.

The same Kotlin preview container served traffic before and after the drill. HTTPS passed and anonymous requests for the desk and events returned HTTP 401. Owner sign-in on TypeScript and production credential renewal remain separate checks.

#### RC5 production switch, 29 December 2026

The first SSH connection timed out before the VPS command ran. At 10:49 UTC the [promotion](https://github.com/andrepaim/parallax/actions/runs/52504411364) repeated the restore drill, stopped Kotlin, took the final snapshot and started the pinned TypeScript server, web client and daily backup service. The [post-switch check](https://github.com/andrepaim/parallax/actions/runs/52504557459) passed. The Kotlin container remains stopped for rollback.

The public health endpoint returned HTTP 200. Anonymous desk and event requests returned HTTP 401. The Google redirect used the registered callback. The live assets matched the release and the mobile toolbar colors matched the page background in both light and dark mode. These checks cover the public routes. Verify saved stories, questions and job progress in a fresh owner session, and monitor normal production use for credential renewal.
