# Development

Use Linux or WSL with Bash, npm and the Node release in [server/.node-version](../server/.node-version). Run commands from the repository root. The writer uses Linux record locking and Node SQLite.

## Demo

```sh
cd server
npm ci --ignore-scripts
npm run build
node dist/test/demo.js 4801
```

Open [Quarry](http://127.0.0.1:4801/#/story/quarry). This disposable desk uses [fictional data](../server/test/fixtures.ts) and scripted answers. Stop it with Ctrl+C. Restart it before each browser test because the test changes the demo.

## Checks

```sh
cd server
npm ci --ignore-scripts
npm test
npm run test:contract
node --test ../deploy/compare-snapshot.test.mjs
npm audit
cd ..
bash deploy/test-deploy-desk.sh
```

TypeScript checks unused variables and parameters. The contract test compares API output at a fixed time with [examples](../tests/contracts). Review any contract changes with the corresponding client and server changes. The shell tests use stand-ins for Docker, Git, SSH execution and HTTPS.

With a fresh demo running, use another terminal at the repository root. Set CHROME to the path of a local Chrome or Chromium executable.

```sh
tools=$(mktemp -d)
npm install --ignore-scripts --prefix "$tools" playwright-core@1.66.1
export PLAYWRIGHT="$tools/node_modules/playwright-core"
export CHROME="$(command -v google-chrome || command -v chromium)"
node tests/browser/check-page.mjs 4801
```

For screenshots, start a fresh demo and pass an existing output directory after the port. This allows remote fonts. Check the rendered images before copying the three files named in the [README](../README.md).

## Containers

With Docker and Compose v2, run `bash deploy/rehearse.sh`. It builds both images, checks hosted access with fictional credentials, restarts the web service and tests backup and restore in disposable volumes. It uses local image tags ending in `:test`. Keep production hosts separate from development.

[CI](../.github/workflows/ci.yml) also exercises both images behind a temporary HTTPS proxy, including a dropped response, session handling, event heartbeats and a web restart during a job. [Release](../.github/workflows/release.yml) reuses those checks and publishes the tested images. See [deployment](deployment.md) for the separate production step.
