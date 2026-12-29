# TypeScript desk server

The [TypeScript server](../../docs/plans/backend-split.md#phase-1-replace-the-server-in-typescript) runs the API, SQLite writer, jobs and providers on the VPS. Use separate data and credentials for testing. The writer requires Linux and excludes the Kotlin writer through the same POSIX file lock.

## Build and test

Use the Node 24 release in `.node-version`. From this folder run

```sh
npm ci --ignore-scripts
npm test
```

To compare against the current Kotlin executable, use JDK 21 and run

```sh
(cd .. && ./gradlew test installDist readContract)
npm run test:reference
```

The comparison creates a temporary desk through the Kotlin CLI, adds synthetic usage while the SQLite write-ahead log is open and compares both reports. The second comparison generates an invented Kotlin desk and checks the list and each story over HTTP at a fixed time. The test suite never opens the user's desk or calls a provider.

## Run in isolation

From this folder, build with `npm run build` and run a private instance on loopback. Use a fresh folder for a rehearsal. Saving links or questions can use real providers once configured.

```sh
workspace=$(mktemp -d)
export XDG_DATA_HOME="$workspace/data" XDG_CONFIG_HOME="$workspace/config" CODEX_HOME="$workspace/codex"
node dist/src/main.js serve 4748
```

Run `node dist/src/main.js phase0 usage` on a stopped test desk. Use `phase0 snapshot` for a read-only report on a running one. The path is `$XDG_DATA_HOME/parallax/desk.db`, defaulting to `~/.local/share/parallax/desk.db`. The current and versioned API accept JSON. Use `/api/v1/health` for liveness and `/api/v1/status` for provider and job status. A public bind requires the [owner configuration](../README.md#google-sign-in-on-the-vps). Every Codex request uses the same serial queue.

For a consistent copy run `node dist/src/main.js backup FILE`. This works while the server is running, including with a read-only data mount when its WAL and shared memory files are present. For a stopped desk let SQLite create its sidecars in a writable directory. Restore only to an empty data directory with `node dist/src/main.js restore FILE`. Existing files are never overwritten. A snapshot contains private content and usage history. Account for any later calls before resuming work.

Run `phase0 check` in the non-root candidate image. The diagnostic commands `phase0 read LINKS`, `phase0 search`, `phase0 ai`, `phase0 web`, `phase0 load LINKS NAME` and `probe LINKS NEW_DIRECTORY` follow the [Phase 0 guide](../PHASE0.md). Test stories live separately in `load-NAME/desk.db`. A restart with the same name resumes that TypeScript run. Use separate test storage from the Kotlin worker. Never combine live credentials with an unreviewed image.

For the local page, add `--web ../web` after the port or use `PARALLAX_RUNTIME=typescript ../parallax serve 4748` with the temporary paths above. The launcher builds the candidate before starting it. Its default stays on Kotlin during the transition. Build the independent static site from the repository root with `docker build -f desk/web/Dockerfile desk`. It contains only the public assets and their HTTP handler. The share target fills in the field and waits for Save.

After generating the reference fixture, run `node dist/test/demo.js 4801` for the browser checks. It copies the invented desk into a temporary directory and uses fake answers. Run `node ../check-page.mjs 4801` with `PLAYWRIGHT` and `CHROME` set as in CI. The suite adds and deletes stories. Only point `PARALLAX_TEST_URL` at a fresh disposable demo.

The [public JSON examples](../contract) use the Kotlin Quarry story with a fixed clock. After `readContract`, use `npm run test:reference` to check the examples or `UPDATE_DESK_CONTRACT=1 npm run test:reference` to regenerate them after an intentional API change. Review the JSON diff before merging.

For `POST /api/v1/story/{id}/ask` and `/again`, the web client sends `allowWeb: true` when the reader enables search. Omission keeps older clients on story-only answers. The setting is part of the question's retry identity. If the first pass identifies a searchable gap, the worker publishes the story points with `waiting: true` and `webStatus: "searching"`. The optional lookup uses the existing Monid search and page limits. Searching and reading share 40 seconds, and pages read by then are used even if another site is still loading. A second tool-free answer request runs only if a new page can be read. It waits its turn and has the same time limit as any other AI request. A search phrase that looks like an email address, link, phone or account number, or key is never sent, and neither is a copy of the question. The final status is `found`, `empty` or `unavailable`. Each additional point has `web: true` and its own quoted passages. The `read` and `newer` counters refer to story sources only.

CI also runs `deploy/check.sh` with a disposable Traefik instance, local TLS and a simulated Google exchange. The mock login exists only in the mounted demo file. Never mount that file into a deployed server.
