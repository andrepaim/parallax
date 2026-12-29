# Operations and recovery

## Local desk

Run these commands from the repository root with the same user and XDG paths as the running desk. The snapshot report reads aggregate usage without opening a second writer. Backup checks integrity and refuses an existing target. Keep the backup outside the checkout.

```sh
./parallax diagnose snapshot
umask 077
target="$HOME/desk-$(date -u +%Y%m%dT%H%M%SZ).db"
./parallax backup "$target"
scratch=$(mktemp -d)
XDG_DATA_HOME="$scratch" ./parallax restore "$target"
node deploy/compare-snapshot.mjs "$target" "$scratch/parallax/desk.db"
```

Keep the scratch directory private and remove it after inspection. Restore requires an empty destination with no existing database or sidecars. For an actual recovery, stop the writer, preserve the original directory, restore into a new data root and start with that `XDG_DATA_HOME`. Verify the contents before switching your normal launcher.

For a live provider check, stop the writer first and run `./parallax diagnose search` for Monid, `./parallax diagnose ai` for structured Codex output or `./parallax diagnose web` for Codex web discovery. These use fixed sample prompts and consume real provider capacity. Ask uses a separate conditional lookup through Monid.

## Hosted desk

In a reviewed checkout matching the running release, initialize a Bash session with the public host and both image pins.

```bash
host=desk.example.org
mapfile -t images < deploy/release
desk_compose() {
  sudo env PARALLAX_HOST="$host" PARALLAX_SERVER="${images[0]}" PARALLAX_WEB="${images[1]}" \
    docker compose --env-file /dev/null -f deploy/compose.yaml "$@"
}
desk_compose ps
curl -fsS "https://$host/api/v1/health"
curl -sS -o /dev/null -w '%{http_code}\n' "https://$host/api/v1/desk"
```

Expect three healthy services, a JSON health response and HTTP 401 for the anonymous desk. Sign in to check Settings, the search budget and overdue jobs. A successful health response alone says nothing about provider access.

| External volume | Contents |
| --- | --- |
| `parallax-preview_data` | SQLite database, WAL and writer lock |
| `parallax-preview-google` | Google client, owner and optional Monid key |
| `parallax-preview_codex` | Codex credentials |
| `parallax-backups` | Daily, drill and switch snapshots |

### Private desks

In a deployed checkout with the installed production bundle, run one of the following as the VPS administrator. Replace the example address with the reader's exact personal Gmail address. Check any Google OAuth audience restrictions before sign-in.

```bash
sudo bash deploy/users.sh add reader@gmail.com
sudo bash deploy/users.sh list
sudo bash deploy/users.sh disable reader@gmail.com
sudo bash deploy/users.sh enable reader@gmail.com
```

The helper takes the deployment lock, checks the running image against the pins, stops the server, runs the `users` command with the database writer lock and restarts the server. Every command, including listing, briefly interrupts access and clears sessions. The original owner cannot be disabled. Disabling another account retains its stories and queued work. Enabling it resumes processing. Use the same URL for all readers. An added reader starts with an empty desk.

Snapshots contain all accounts and signed-in identity bindings. A full restore also restores the earlier enablement state. Review the account list and reconcile any revoked accounts before reopening the site. Keep backups and command output private.

### Credentials

To sign in or renew Codex, stop the server while the helper uses the same credentials. Keep the device code private. Run in the Bash session above.

```bash
(
  set -e
  desk_compose stop server
  trap 'desk_compose start server' EXIT
  desk_compose run --rm --no-deps --entrypoint codex server login --device-auth
  desk_compose run --rm --no-deps --entrypoint codex server login status
)
```

Keep the initial owner address fixed. To rotate the Google client or Monid key, edit the private files described in [deployment](deployment.md) and run `sudo bash deploy/setup.sh configure "$host" "$HOME/.config/parallax"`. Omitting the optional key file leaves an existing key in place. A restart clears browser sessions.

### Backup health and restore

The backup service checks hourly for the current UTC day’s file. Health requires a nonempty daily file less than 25 hours old. Review `desk_compose logs --tail 20 backup` and `desk_compose exec -T backup ls -lt /backups`. Keep an encrypted off-host copy and monitor available space. Store separate recovery copies of credentials. The daily job has no retention policy.

Run the **drill** operation in [Deploy Desk to VPS](../.github/workflows/deploy-vps.yml) with the current installed bundle. It snapshots the running desk, restores to a new volume with networking disabled, compares every row, reports counts and removes only that scratch volume. The snapshot stays on disk. Investigate mismatches privately before deploying.

To recover a specific file, choose a verified snapshot on the backups volume. Stop the affected services and retain the original volume. Create a separate destination and validate it before starting any writer.

```bash
snapshot=/backups/desk-YYYY-MM-DD.db
desk_compose stop web server backup
recovered=$(sudo docker volume create)
opts=(--rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges
      --tmpfs /tmp -v parallax-backups:/backups:ro)
sudo docker run "${opts[@]}" -v "$recovered:/data" "${images[0]}" restore "$snapshot"
sudo docker run "${opts[@]}" -i -v "$recovered:/data:ro" --entrypoint node "${images[0]}" \
  --input-type=module - "$snapshot" /data/parallax/desk.db < deploy/compare-snapshot.mjs
```

Record the new volume name. The installed switch and drill use the fixed production data name. Before resuming automated deployments, restore the verified snapshot into an empty production data volume with the same restore command. Preserve the original volume’s contents separately first. Never copy a live SQLite file without its journal or run two writers. Start with `desk_compose up -d --wait`, check the owner view and run another drill.

### Failed release

Inspect `sudo journalctl -u parallax-deploy.service` and the running digests before retrying. On failure the switch attempts to recover the previous server and web images. To roll back a healthy but faulty release, revert the [pins](../deploy/release) through a reviewed pull request and run **verify** then **update**. Check database compatibility first. Image rollback leaves current data in place. Restore an older database only when you accept losing subsequent changes.
