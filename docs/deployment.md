# Deploy Parallax

Production runs [three services](../deploy/compose.yaml) on Linux. The API owns SQLite, the web container serves assets and an isolated backup container writes daily snapshots. Keep existing external volume names when updating a host.

## First installation

1. Prepare Docker Engine with Compose v2, Bash, Git, curl, flock, systemd, OpenSSH and sudo. Point DNS at the host. Configure Traefik with its Docker provider, access to container addresses, a `websecure` HTTPS entrypoint and a `letsencrypt` certificate resolver. The application publishes no host ports. Ensure Docker can pull the pinned GHCR images.
2. From a reviewed checkout on the VPS, set `host` to the public hostname without a scheme. Use a Google OAuth web client with the exact callback `https://HOST/api/v1/auth/google/callback`. Replace HOST with that hostname. Keep the downloaded client and credentials outside Git.
3. Make a private directory such as `$HOME/.config/parallax` with `google/client.json`, `google/owner-email` containing one personal Gmail address, and optionally `retrieval.env` containing only `MONID_API_KEY=your-key`. Restrict directories to mode 700 and files to 600.
4. In Bash, from the repository root, run the following with your hostname.

```bash
host=desk.example.org
sudo bash deploy/setup.sh bootstrap "$host" "$HOME/.config/parallax"
mapfile -t images < deploy/release
sudo bash deploy/switch.sh preflight "$host" "${images[@]}"
```

Bootstrap refuses any existing production volume. If interrupted, inspect all four volumes before continuing. Keep any data intact. Use [operations](operations.md) to sign in to Codex, change credentials and check backups. Test owner access in a normal browser.

## Connect GitHub Actions

Create a dedicated Ed25519 deployment key outside the repository. Put the public key on the VPS and the private key in GitHub’s `production` environment. Restrict the environment to `main`. Set variables `VPS_HOST`, `VPS_USER=parallax-deploy` and optionally `VPS_PORT` (default 22). Set secrets `VPS_SSH_KEY` and `VPS_HOST_KEY`. The latter is the full public host key line from `/etc/ssh/ssh_host_ed25519_key.pub`, verified on the trusted VPS console.

Install from the reviewed checkout as an administrator. Repeat when changing the deployment scripts, Compose file or public key.

```sh
sudo /bin/bash deploy/install-deploy.sh "$host" "$HOME/.config/parallax/deploy-vps.pub"
```

The [installer](../deploy/install-deploy.sh) sets up a restricted SSH command, a fixed sudo rule and a root-owned bundle. Never grant passwordless sudo for the installer. The Action sends an operation and commit ID. The installed service checks upstream main and fetches only the [release pins](../deploy/release). A merge cannot replace the installed scripts. Refresh older bundles before using the live restore drill.

## Upgrade a single-owner desk

1. First deploy the compatibility release with a schema guard. Verify the current owner and keep the existing `google/owner-email` file unchanged. Make an off-host backup and run a restore drill.
2. Before enabling private desks, repeat the installer step above from the reviewed multi-user release. This updates the compatibility probe and snapshot comparison on the VPS. Deploy both the web and server images together.
3. At first startup the writer migrates schema 0 to 1 in a single transaction. It assigns all existing stories, jobs, settings, usage and retries to the configured owner. Verify the original desk and run a fresh drill before [adding a reader](operations.md#private-desks). Store the resulting snapshot off-host. The current day's daily file may predate the migration.
4. A migrated database requires the same login mode and initial owner. An incompatible automatic rollback stops the deployment for manual recovery. Keep the migrated volume intact. Prefer a compatible forward fix. Returning to a single-owner release requires an isolated restore of the pre-migration snapshot and loses later activity on the restored desk.

## Release and update

1. Merge reviewed changes after [CI](../.github/workflows/ci.yml) passes. From current main, push a new annotated tag matching `desk-v*`, for example `desk-v0.1.0-rc.9`. The [release workflow](../.github/workflows/release.yml) retests and publishes both images.
2. Review the immutable digests in the job summary. Update `deploy/release` in a pull request with exactly two lines, server first and web second. A web-only update can retain the current server digest to preserve sessions. Merge after CI.
3. Run [Deploy Desk to VPS](../.github/workflows/deploy-vps.yml) on main with `verify`, then `update`. Verify checks the current installation and requested references. Update pulls the pair, rechecks main, snapshots before replacing a writer and checks the new routes. A failed switch attempts to restart the previous pair.
4. Check [health and recovery](operations.md), sign in again after a server restart and verify a saved story and a cited answer. The separate `drill` operation compares an isolated restore with its snapshot.

Merges and tags leave production unchanged until the manual update. A disconnected SSH client can leave the systemd job running. Check `sudo journalctl -u parallax-deploy.service` before retrying.
