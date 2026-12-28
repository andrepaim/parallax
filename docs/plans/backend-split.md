# Backend on a VPS, separate interfaces · Plan

**28 December 2026 · Phase 0 in progress.** The owner confirmed Google sign-in and live AI answers in the bundled VPS preview over HTTPS. See the [measurements](#phase-0-results) before the remaining Phase 1 work. Follows the [desk plan](desk.md).

## Goal

The desk's server runs all day in Docker on a VPS. The web page becomes a separate client of it, and a future Android app is a second client. One reader, one server, one set of stories: what is read on the phone is read on the PC.

Out of scope: several users, moving the legacy app's data, and building the Android app itself.

## What the code allows today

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
| Four ordinary and two urgent Codex processes can share one sign-in | `Codex.kt` |

## Target

```text
Browser ─┐                     VPS, Docker Compose
         ├─ HTTPS ─ Traefik ─┬─ /          web (static files)
Android ─┘                   └─ /api/*     server (Kotlin) ─ stories · Codex · Monid
```

- **Two images.** `web` can be updated without interrupting jobs in `server`.
- **One address.** The page and API share an origin, so there is no CORS, and the event stream can use a cookie.
- **No published application ports.** The existing Traefik instance terminates TLS and routes by hostname and path. The Kotlin server verifies sessions itself, including requests reaching it directly over a Docker network.
- **The PC version still works.** `desk/parallax` serves the page folder itself, on `127.0.0.1`, without sign-in.
- **The Kotlin server, SQLite and the job queue stay.** One reader does not need a framework, PostgreSQL or a separate worker.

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
| `GET /devices`, `POST /devices/{id}/remove` | List and revoke the owner’s other sessions | Planned |
| `GET /desk`, `GET /story/{id}`, `GET /settings`, `POST /settings` | As today | Path only |
| `GET /events` | Names the story that changed | Path only |
| `POST /save` | Save links or text | Optional `requestId`, same `saved` array |
| `POST /story/{id}/ask` | Ask a question | Optional `requestId`, returns `{storyId, questionId}` |
| `POST /story/{id}/seen` | Mark the displayed version read | Notify other screens when `seenAt` advances |
| `POST /story/{id}/{refresh,follow,move,text,again,forget,delete,restore}` | As today | Path only |

- An error is `{"error": "English text", "code": "not_signed_in"}`. Codes are part of the contract and the text is not.
- A story and a row gain `problemCode` and `retryAt` beside `problem`.
- `/api/*` without a version is removed in the same change, because the page is its only client.

### Retrying a save or question

- Both clients generate one UUID per submission and reuse it after a lost reply, including offline retries. A deliberate second submission gets a new UUID. Without `requestId` there is no retry guarantee.
- After authentication, look up the ID before checking whether the story still exists. For seven days, replay the original result for the same operation, target and input. A different fingerprint under the same ID returns `409 request_conflict`. Hash the route, target and normalized input, excluding the UUID. Expire records during normal operation.
- Validate the whole batch first. In one SQLite transaction, check the unique request ID, apply all story and job writes or append the question, and store the result. Refactor the per-link transactions in `Store.add` so the batch owns the commit. Wake workers and notify screens only after commit.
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

Each phase is one pull request or a few, and leaves the PC version working.

### Phase 0. Can the VPS run the desk reliably?

Run the [Phase 0 checks](../../desk/PHASE0.md) with `desk/phase0.sh`. `PhaseZero.kt` runs the manual diagnostics separately from the unchanged sequential `probe`. The existing PC defaults still apply.

Measure page access, sign-in over time, capacity and account limits before committing to the VPS.

1. Write `desk/Dockerfile`: build with a JDK, run on a slim JRE, and add a pinned Codex CLI (0.180.0 is the version in use). The build context is the repository root, because of the seven Android files. The ignore file admits only those and `desk/`. Provide a writable temporary directory for the SQLite native library and Codex scratch files on the read-only image.
2. Sign in on the VPS and add the Monid key. For plan sign-in, serialize all `codex exec` calls across both queues, including web search. Acquire the shared permit before counting the call and starting its timeout. Release it only after the process exits.
3. Stop the PC desk before making live requests. `Usage` tracks rolling limits in a local database. Stopping one machine does not transfer its counters. Account for calls on both machines, including probes, or wait for the longest window (24 hours) to clear before switching. Use the same limits on both.
4. Run `probe` with the same ten links as step 0. It measures one story at a time. Run the separate load and sign-in tests below with the intended production settings.

| Check | PC, 26 December | Continue if the VPS gets |
| --- | --- | --- |
| Saved links that opened | 10 of 10 | at least 8 |
| Pages read, of those found | 167 of 202 (83%) | at least 70% |
| First timeline within 30 seconds | 10 of 10 | at least 7 |
| Codex answers and web search, inside the container | work | both work |
| Sign-in across renewal and container recreation | not measured | a real request succeeds after each, without another login |
| Four stories and two urgent requests submitted together | not measured | all finish within the VPS resource budget, with no out-of-memory kill or lost work |
| Calls across both machines | counted locally | combined usage stays within every rolling limit |

**If page reading fails**, keep the desk on the PC and repeat the checks there. **If sign-in or performance fails**, keep the PC setup while evaluating an approved API key or a lower workload. Repeat the checks with the chosen configuration. An unobserved renewal stays pending. Do not work around publishers’ refusals.

### Phase 1. A stable API with sign-in

The hosted Google login endpoints already use the versioned prefix. The other operations still use `/api/*` until this phase migrates the server and page together.

**Files:** `Server.kt`, `Main.kt`, `Store.kt`, `Engine.kt`, `View.kt`, `GoogleAuth.kt`, and `desk.js`.

- **Version.** Move to `/api/v1`. Fields may be added but not renamed or removed. Clients ignore fields they do not know.
- **One Google account.** Keep the server-side owner check on every sign-in. Extend session management so the owner can see and revoke other sessions in Settings.
- **Addresses.** `PARALLAX_BIND` and `PARALLAX_ORIGIN`. The server refuses to start on anything but loopback without an origin, and sign-in is then always on.
- **Safe repeats.** Implement the transaction and client retry rules above. Update `desk.js` to consume the new `ask` reply.
- **Read marks.** Keep the existing server clock and monotonic `seenAt`. Emit `changed(id)` after a committed advance. Other screens reload through `/events`. Older or repeated marks must not cause an event loop.
- **Machine-readable problems.** Keep the English text and add a code and `retryAt`. The page currently finds times inside sentences with a pattern.
- **Status.** `/api/v1/health` says only that the server runs. `/api/v1/status`, behind sign-in, reports Codex signed out, a refused Monid key and overdue jobs. On a VPS nobody sees the terminal.
- **Contract tests.** Save example replies as JSON files. The server tests must produce them, and each client's tests must read them.

**Done when** protected routes reject missing and revoked tokens, sign-in state works only once, and foreign origins are refused. Existing `ServerTest` cases pass with only their paths changed and the PC version starts as before.

### Phase 2. The page on its own

**Files:** `desk/web/`, `desk/web/Dockerfile`, `Server.kt`, `desk/parallax`, `check-page.mjs`.

- Move `desk/src/main/resources/web` to `desk/web`. The server serves a folder only when started with `--web`, which `desk/parallax` does.
- Serve static files from the web image. Configure compression and security headers at the proxy, leaving event streams unbuffered.
- Keep the sign-in page and sign-out action. Add the session list and server status. Replace messages about “this PC”.
- Run `check-page.mjs` against both the local version and the containers. Accept an HTTPS base URL and use two independent browser sessions for synchronization checks.

A story reply was 70 to 142 KB in the ten test stories, and 12 to 26 KB compressed. Compression is enough, so partial updates are not needed.

**Done when** `web` can be replaced while a story is being built, without the story noticing.

### Phase 3. Deploy and move

**Files:** `deploy/compose.yaml`, `deploy/README.md`, `Main.kt`, `Store.kt`, `.github/workflows/desk.yml`, `README.md`, `desk/README.md`.

- Create `deploy/compose.yaml` with `server` and `web`. Leave the root Compose file to Pronto. Use the VPS’s existing Traefik instance and certificate resolver.
- Run both containers as ordinary users with read-only root filesystems and no extra privileges. Only `server` receives the writable stories and Codex volumes and read-only Monid and Google configuration.
- Route the exact hostname over HTTPS. Send `/api/*` to the server without stripping the prefix and the remaining requests to the static site. Preserve Host and Origin. Keep provider egress. Rate-limit sign-in, redact callback queries and cookies from logs, and keep application ports off the host.
- Keep the writable temporary directory tested in phase 0. If it is mounted `noexec`, set `org.sqlite.tmpdir` to a writable directory that permits loading the SQLite library.
- Add `parallax-desk backup FILE` using SQLite’s `VACUUM INTO`. Run it nightly, keep a copy off the VPS, and test a restore. Treat snapshots as private.
- Add `parallax-desk restore FILE` for an empty data directory with the server stopped. Take `desk.lock`, check integrity on a staged copy before making it live. Fail closed if any step fails. Preserve stories, jobs, usage, settings and retry records. Account for provider calls since the snapshot before resuming jobs. Sign in with Google again after starting the server.
- Build the images in GitHub Actions on `desk-v*` tags. Tags starting with `v` would trigger Pronto's deployment.

Moving the stories:

1. Run `desk/parallax autostart off` and stop the desk on the PC. Account for any recent VPS test calls missing from the PC ledger as in phase 0.
2. Make a copy with `backup`. Copying only `desk.db` can lose recent changes, because they sit in a second file until SQLite merges them.
3. Run `restore` on the VPS, start, sign in with Google and compare story, source and question counts.
4. Keep the PC copy, unused, for two weeks. Two running servers would check every story twice and pass the limits.

**Done when** all stories have migrated, overdue checks run, a restart resumes unfinished work, and the owner can sign in over public HTTPS. No other account can read data or submit jobs.

Then update the README. "Runs on your own PC", "no hosted service" and the data table will no longer be true for this setup.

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

The branch-only `desk-phase0.yml` builds the image, runs the desk tests and checks the offline container. Replace it with `desk.yml` in phase 1 for the first two levels and add the two-image checks in phase 2. Real accounts stay off CI.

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
| 0.9 | Compare usage before and after the run across both machines | Combined minute, hour and day totals respect the applicable limits. Include AI calls, searches, rendered pages and social requests |

Record configuration, resource limits, timings, usage totals and outcomes in this file. Omit links, page text and credentials. Compare latency under the selected concurrency policy with the sequential baseline.

### Phase 0 results

28 December 2026 · [Initial VPS test revision](https://github.com/andrepaim/parallax/commit/099a7f3cd76becdc5b9610c556985ba57e272a00). Keep the remaining Phase 1 work and deployment on hold until the outstanding [live checks](#live-vps-measurements-28-december-2026) pass.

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

**`GoogleAuthTest.kt`**

- only the verified owner can sign in. Another account, aliases and a missing or unverified email fail
- a missing or mismatched browser cookie, expired or repeated state, or incorrect nonce cannot create a session
- require a signed Google ID token for this client and reject redirects from the token endpoint
- a missing owner, multiple addresses, missing credentials or unregistered callback blocks startup
- signed-out or expired sessions cannot access data or receive further events
- a browser never receives its token in the reply body
- the cookie is `HttpOnly`, `Secure`, `SameSite=Strict` and has the `__Host-` prefix

**`ServerTest.kt`, added to the existing cases**

- all data routes and the event stream require a session. Only static files, the Google login and callback, and the planned minimal health check are public
- a cookie with a missing or foreign `Origin` changes nothing
- forged identity headers and arbitrary bearer tokens grant no access
- a wrong `Host` is refused in both modes
- the server does not start on `0.0.0.0` without `PARALLAX_ORIGIN`
- on loopback without an origin, everything works without sign-in, as today
- `/health` reveals nothing except that the server runs
- keep provider credentials, hashes and session tokens out of response bodies

**`EngineTest.kt` and `StoreTest.kt`, new cases**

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

**`ContractTest.kt`, new**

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
| 3.3 | Compare numbers of stories, sources and questions with the PC copy | Equal |
| 3.4 | Restart the VPS | Same HTTPS address, fresh Google sign-in, existing stories intact and overdue jobs resume |
| 3.5 | Restore last night’s backup into an empty volume with live jobs stopped | Story, source and question counts match the snapshot. Old credentials fail. Sign in again before use |
| 3.6 | Sign Codex out | The page says so. After signing in again, waiting stories continue |
| 3.7 | Save one link each from X, Reddit, Hacker News and a news site | Four complete stories |
| 3.8 | Leave it running for a week | No missed check, no exceeded limit, stable memory and no unexpected sign-out |

### Phase 4

Automated, in `check-page.mjs`: the manifest is valid; a shared link fills the box and saves nothing until the tap; shared text that is not a link is offered as text; the page fits at 380 pixels.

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
| The PC and VPS share limits but keep separate counters | Run one server at a time and account for both ledgers during each switch |

## Sources

- [Codex sign-in](https://learn.chatgpt.com/docs/auth) and [Codex authentication for automation](https://learn.chatgpt.com/docs/auth/ci-cd-auth). Device sign-in is in beta and must be enabled in ChatGPT’s security settings. The automation guide covers token renewal and concurrent jobs.
- [Google OpenID Connect](https://developers.google.com/identity/openid-connect/openid-connect), [ID token verification](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) and [Traefik Docker routing](https://doc.traefik.io/traefik/reference/routing-configuration/other-providers/docker/)
- [Docker bridge networking and published ports](https://docs.docker.com/engine/network/port-publishing/)
- Step 0 results, kept outside Git with the stories
