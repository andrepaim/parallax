# TypeScript desk server

The first [migration milestone](../../docs/plans/backend-split.md#phase-1-replace-the-server-in-typescript) reads usage from an existing SQLite database. The Kotlin service still runs the desk and owns all writes. This build has no scheduler, provider access, hosted sign-in or public listener.

## Build and test

Use the Node 24 release in `.node-version`. From this folder run

```sh
npm ci --ignore-scripts
npm test
```

To compare against the current Kotlin executable, use JDK 21 and run

```sh
(cd .. && ./gradlew test installDist)
npm run test:reference
```

The comparison creates a temporary desk through the Kotlin CLI, adds synthetic usage while the SQLite write-ahead log is open and compares both reports. It never opens the user's desk or calls a provider.

## Inspect an existing ledger

The path is `$XDG_DATA_HOME/parallax/desk.db`, defaulting to `~/.local/share/parallax/desk.db`. Run these commands after building. The second starts the local API on port 4748.

```sh
node dist/src/main.js phase0 snapshot
node dist/src/main.js serve 4748
```

- `GET /api/v1/health` returns only `{"ok":true}`.
- `GET /api/settings` and `GET /api/v1/settings` return the configured limits and rolling daily counts. Search and Google sign-in are disabled in this build.
- A missing or unreadable ledger produces a failed snapshot and HTTP 503 for settings. The reader never initializes the desk.

The server binds to `127.0.0.1` and refuses a public origin or non-loopback bind. Keep it off the reverse proxy. Use the existing [VPS preview](../../deploy/README.md) for live work.
