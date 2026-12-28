# Google sign-in preview

This preview runs the current desk with its bundled UI, a separate persistent database and, by default, no Monid or Codex account. Use it to verify Google sign-in before migrating stories or testing provider accounts. It does not mount the PC or Phase 0 data.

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
