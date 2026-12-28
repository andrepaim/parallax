# TypeScript desk server

The [TypeScript server](../../docs/plans/backend-split.md#phase-1-replace-the-server-in-typescript) reads the desk, stories, settings and usage from an existing SQLite database. The Kotlin service still runs the desk and owns all writes. This build has no scheduler or story writes. Hosted mode requires the same Google owner configuration as Kotlin.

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

## Inspect an existing desk

The path is `$XDG_DATA_HOME/parallax/desk.db`, defaulting to `~/.local/share/parallax/desk.db`. Run these commands after building. The second starts the local API on port 4748.

```sh
node dist/src/main.js phase0 snapshot
node dist/src/main.js serve 4748
```

- `GET /api/v1/health` returns only `{"ok":true}`.
- `GET /api/settings` and `GET /api/v1/settings` return the configured limits and rolling daily counts. Search is disabled in this build.
- `GET /api/desk` and `GET /api/story/{id}` return current rows and story views. Both are also available under `/api/v1`. The reader sees scheduled job steps but has no running jobs of its own.
- A missing or unreadable ledger produces a failed snapshot and HTTP 503 for settings. The reader never initializes the desk.

Local mode binds to loopback. Configure Google before any hosted test. The candidate stays off public routes until promotion. Use the existing [VPS preview](../../deploy/README.md) for live work.
