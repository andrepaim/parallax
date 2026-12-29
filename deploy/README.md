# Deploy the TypeScript desk

The VPS runs the [pinned TypeScript release](release). Use [Deploy Desk to VPS](#deploy-typescript-from-github-actions) with `verify` to check it and `update` for subsequent releases. The daily backup service stores snapshots on this VPS.

**Keep the Kotlin preview stopped after promotion.** Both servers use the same data and provider credentials. Only the [rollback procedure](#switch-and-rollback) should restart the preview. The initial migration instructions below apply to hosts still running Kotlin. The root Compose file belongs to Pronto.

## Rehearse without accounts

From a reviewed checkout, run `sudo /bin/bash deploy/rehearse.sh` on a Docker host. The build downloads dependencies. The checks use new disposable volumes, network-disabled containers, an invented Google client and no host ports. They exercise authentication rejection, health, a web restart, backup and restore. CI runs this same script. The passwordless [Phase 0 helper](../desk/PHASE0.md#keep-the-restricted-refresh-on-typescript) can refresh the isolated worker selected by the administrator. It cannot promote a release.

A release tag matching `desk-v*` runs the tests and pushes the tested images to GHCR. Use the full server and web references ending in `@sha256:…` from the workflow summary. Use only reviewed tags from main. After the publish job succeeds, copy the server and web references, in that order, into [release](release). Review and merge that two-line file before dispatching a deployment. The release workflow does not deploy anything. Configure read access to the packages on the Docker host if needed.

## Before promotion

1. Run the [Phase 0 workload](../desk/PHASE0.md) using the [candidate worker switch](../desk/PHASE0.md#typescript-rehearsal-on-an-existing-installation) after the Kotlin test worker is stopped. This reuses the isolated test ledger and keeps the candidate stories separate. Keep its usage history and count the preview and diagnostic calls too. Verify renewal, restart, performance and recovery before promotion.
2. Check the host Traefik configuration supports per-router access log exclusion and the Docker provider in host network mode. Disable any upstream logging of query parameters, cookies and authorization headers. Use the existing websecure entry point, letsencrypt resolver and registered Google hostname.
3. Run the VPS restore drill below. Reconcile every write and provider call after the snapshot before returning restored data to service.

### Local backups and restore drill

The current deployment keeps backups on this VPS. From a reviewed checkout, use the public hostname and the [RC5 image pair](https://github.com/andrepaim/parallax/actions/runs/52497739286) pinned in [release](release). The first command checks Compose without Docker daemon access. The second requires administrator access to the Docker volumes.

```sh
mapfile -t release < deploy/release
bash deploy/switch.sh verify "$host" "${release[@]}"
sudo /bin/bash deploy/switch.sh drill "$host" "${release[@]}"
```

The drill checks the live preview, takes an online SQLite snapshot from a read-only mount and restores it into a new Docker volume with networking disabled. It compares every row in both databases, including question bodies, job attempts, settings and duplicate usage entries. Only totals are printed. The temporary restore volume is removed and the verified snapshot stays in `parallax-backups`. No credentials are mounted during the drill.

After verification the drill starts only the network-isolated backup service and checks HTTPS again. It leaves the current writer and routing in place. The service checks hourly for a verified snapshot for the current UTC day. Its health check requires a nonempty daily snapshot from the past 25 hours. Backups continue through promotion and rollback. Monitor disk space, snapshot age and service health. No snapshots are automatically deleted or exported. These backups do not protect against loss of this VPS. Protect backup access like the original database and keep credentials separate.

## Switch and rollback

Set `server=${release[0]}` and `web=${release[1]}` from the same reviewed release as the drill. Keep a record of both references.

Only during the planned maintenance window, drain user activity and check the preview has no in-flight jobs. Record the old image ID, routes and configuration. Set the following variables to the hostname and both full image references. Validate with `bash deploy/switch.sh verify "$host" "$server" "$web"`. Recheck the digest pair before switching.

```sh
sudo /bin/bash deploy/switch.sh promote "$host" "$server" "$web"
```

The command pulls and repeats the restore drill before stopping the preview, takes a final snapshot, starts the API with the existing volumes, then starts the web and backup services. Expect a brief interruption and fresh Google login. Keep the stopped preview container intact. Verify owner access, usage, story contents, queued work, sign-out and live updates. Updating only web later uses `docker compose -f deploy/compose.yaml up -d --no-deps --wait web` with the same PARALLAX_HOST and PARALLAX_SERVER and a new PARALLAX_WEB digest.

If the new services fail to start or pass HTTPS checks, promotion stops them and attempts the rollback below. If automatic recovery fails, keep traffic paused and inspect which writer is active. Check database compatibility and preserve recent calls and writes. Run `sudo /bin/bash deploy/switch.sh rollback "$host" "$server" "$web"` with the deployed references to stop the candidate, snapshot its latest state and start the retained preview on the same volumes. If validation fails, leave both stopped and reconcile the database before resuming. Never run both schedulers. Keep the Kotlin fallback through a week of stable operation and a successful recovery drill.

## Deploy TypeScript from GitHub Actions

[Deploy Desk to VPS](../.github/workflows/deploy-vps.yml) runs manually on `main`. Merges and release tags never switch production. Each run sends only an operation and the commit ID. The root-owned command verifies the current upstream commit, downloads the two digest references from that commit, and uses the installed scripts and Compose file. It shares the migration lock with local switches. The Kotlin preview deployment helper is separate and has no access through this SSH key.

### One-time setup

1. Use a dedicated Ed25519 deployment key. Generate it outside the checkout and store the private key only in GitHub's `production` environment. Restrict that environment to the `main` branch. Protect changes to main, especially release pins, workflows and code that runs with live credentials.
2. In the environment set variables `VPS_HOST` (SSH address), `VPS_USER` (`parallax-deploy`) and optionally `VPS_PORT` (default 22). Set secrets `VPS_SSH_KEY` (the dedicated private key) and `VPS_HOST_KEY` (the complete public key line from the trusted VPS console at `/etc/ssh/ssh_host_ed25519_key.pub`).
3. From a reviewed checkout on the systemd VPS, install the public deployment key and bundle. Supply the public HTTPS hostname without a scheme. The administrator runs this once and repeats it when changing the installed scripts, Compose definition or key.

   ```sh
   sudo /bin/bash deploy/install-deploy.sh "$host" "$HOME/.config/parallax/deploy-vps.pub"
   ```

The installer creates a dedicated SSH account with a root-owned, restricted key and one argument-free sudo command. Never grant passwordless sudo for the installer. The command starts a systemd service so that SSH loss cannot abandon a partially completed switch. Inspect `sudo journalctl -u parallax-deploy.service` on the VPS for details before retrying a disconnected run.

### Operations

Choose **Actions → Deploy Desk to VPS → Run workflow → main**. Use only releases that support rollback on the same database. Plan incompatible migrations separately.

| Operation | Effect |
| --- | --- |
| `verify` (default) | Check release format, Compose, existing volumes and live HTTPS routes. Leave images, containers and data untouched. |
| `drill` | With Kotlin running, pull the pair, verify a snapshot and restore, and start daily local backups. |
| `promote` | After the checks under [Before promotion](#before-promotion), repeat the drill, stop Kotlin and switch to TypeScript. A failed switch attempts to return to Kotlin. |
| `update` | Require an existing TypeScript deployment. Capture the running digests and snapshot before replacing the server. Restore the previous images on failure. |

Both switch operations check the live API, browser page, manifest, sign-in and anonymous rejection. A server replacement briefly interrupts service. Keep traffic drained until owner access and story data are verified. Automatic recovery never replaces live data with an earlier snapshot. If a rollback snapshot fails, inspect the data before restarting either writer. A deliberate return to Kotlin remains an administrator operation.

# Google sign-in preview

This preview runs the Kotlin reference with its bundled UI. Use it on a fresh installation to verify Google sign-in before migrating stories or testing provider accounts. It does not mount the PC or Phase 0 data. Do not run preview setup or provider login commands on the promoted host.

The VPS runs Traefik in host network mode, with the Docker provider enabled. The [Docker labels](https://doc.traefik.io/traefik/reference/routing-configuration/other-providers/docker/) select the hostname, `websecure` entry point, `letsencrypt` resolver and internal port 4747. Only Traefik listens on public HTTP and HTTPS. The preview requires no changes to the existing Traefik container.

## Start

Follow the [Google client setup](../desk/README.md#google-sign-in-on-the-vps). Point the chosen hostname at the VPS. Traefik must be able to receive the certificate challenge on port 80. Keep callback queries and cookies out of proxy logs.

From the repository root on the VPS, run as the owner of the private Google configuration. Replace the example hostname with the one registered in Google.

```bash
host=desk.example.com
bash deploy/preview.sh "$host" validate
bash deploy/preview.sh "$host" up
```

Validation checks the hostname, client, owner and Compose file without Docker daemon access. Startup requests sudo for Docker if needed, builds the image, copies just the two Google files into a private Docker volume through stdin and starts the desk. The server mounts that volume read-only. Running `up` again applies credential and code changes and ends existing sessions. On deployment, Docker will restart the desk after an unexpected exit or a host reboot unless it was explicitly stopped. The one-off sign-in helper stays manual. Editing the Compose file alone leaves an existing container unchanged.

## Connect Monid after testing Google sign-in

Run `bash deploy/preview.sh "$host" monid` in a private VPS terminal. Enter the API key at the hidden prompt. The helper sends it through stdin to a network-isolated container and replaces `/config/parallax/retrieval.env` in the existing preview volume with mode 0600. The application still mounts the volume read-only. Restarting the preview ends existing browser sessions.

Sign in again and check that the missing-key warning clears. This confirms the desk can read the file. A live search is a separate test.

## Sign in to Codex on the VPS

Stop the PC desk and reconcile usage before enabling live work, following the [Phase 0 instructions](../desk/PHASE0.md). The preview has a separate ledger from both the PC and the Phase 0 test container. Allow a full 24-hour quiet window if the totals cannot be reconciled.

From the VPS terminal, run `bash deploy/preview.sh "$host" login` after deploying the preview. Complete device authorization privately. The script pauses the desk, mounts only the preview’s own Codex volume in a one-off helper, checks the sign-in in a second container and brings the desk back with the existing image. On failure it attempts to start the previous desk. Sign in to the web page again afterward. A successful status check only establishes credential persistence. Live answers, web search and natural credential renewal require separate checks.

## Verify and stop

```bash
bash deploy/preview.sh "$host" check
bash deploy/preview.sh "$host" down
```

The check connects to Traefik on the VPS using the public hostname for TLS. It requires a trusted certificate, a sign-in page and an HTTP 401 for anonymous desk requests. Certificate issuance may take longer than the startup check. Repeat `check` without rebuilding.

Before stopping, use a browser on another device to verify the public URL. Sign in with the owner account, check the empty desk, then sign out in Settings. Verify that another account cannot reach the desk. Avoid submitting stories until the provider account checks are complete.

Stopping the preview removes the container and its network. The private `parallax-preview-google`, `parallax-preview_codex` and `parallax-preview_data` volumes stay on the VPS. Stop this preview before configuring a different router for the same hostname.
