# Desk on a VPS · feasibility checks

Run these commands on the Docker host from a clean checkout at the repository root. Nothing publishes a port. The image uses UID 10001 and the script supplies writable temporary space for SQLite and the CLI. Use a Linux host with Docker BuildKit and Bash.

## Restricted VPS access

An administrator can install a fixed set of checks for one local user. From a reviewed checkout on the Docker host, run the following once as that user. The shell opens the private ten-link file before sudo. Each line must be a distinct HTTPS URL.

```bash
sudo /bin/bash deploy/install-phase0.sh < "$HOME/parallax-phase0-links.txt"
```

The installer builds and pins the Phase 0 image, copies the approved inputs and runner into a private root-owned directory, checks the runtime and validates a separate sudoers file. The installation leaves the preview running. Never grant passwordless access to the installer, the checkout, a shell or Docker itself. The helper runs the installed copy even after a Git update.

```bash
helper=/usr/local/sbin/parallax-phase0
sudo -n "$helper" check
sudo -n "$helper" usage
sudo -n "$helper" preview-usage
sudo -n "$helper" read
```

### Optional refresh from GitHub

An administrator can grant the existing operator one more command. It trusts application code merged into the public `andrepaim/parallax` repository's `main` branch with the same data and credentials as the approved Phase 0 image. Enable it only if that branch is trusted. From a reviewed checkout run this once.

```bash
sudo /bin/bash deploy/install-phase0.sh --enable-refresh
```

Then run `sudo -n /usr/local/sbin/parallax-phase0 refresh` without arguments. It resolves the current main commit, builds from that exact GitHub revision using the root-owned Dockerfile and checks the candidate offline before switching the pin. No checkout files, caller-supplied addresses or arguments are accepted. Existing containers keep their image. The preview stays running. The command leaves the approved links, run IDs, account volumes and sudoers files alone.

Changes to the host scripts or Dockerfile require another administrator review and the same enable command. To revoke only this grant, remove `/etc/sudoers.d/parallax-phase0-refresh` and run `sudo visudo -c`.

### TypeScript rehearsal on an existing installation

From the repository root, an administrator can run `sudo /bin/bash deploy/install-phase0.sh --typescript`. It builds and rehearses both images offline with disposable data after downloading dependencies, checks the server through the installed launcher, preserves the current worker image and selects Node for the existing restricted commands. This does not modify sudo permissions, start a live request or switch the preview. It requires the existing helper installation. Never grant passwordless access to the installer.

Use the same commands below, starting with usage and status. The same ledger and dedicated test credentials apply across worker versions. Node stores each load under a separate directory while Kotlin uses a sibling database file. Reconcile usage before any provider calls. By default, `refresh` still builds Kotlin, so avoid it during Node checks unless you opt in below. To resume the old recovery test on its original image, run `sudo /bin/bash deploy/install-phase0.sh --restore-worker` first. Finish any running job before switching.

#### Keep the restricted refresh on TypeScript

If the restricted `refresh` command is already enabled, an administrator can use `sudo /bin/bash deploy/install-phase0.sh --typescript-refresh` in place of `--typescript`. This also installs the reviewed server Dockerfile and selects the fixed `desk/server` context for future refreshes. It keeps the original Kotlin image even if the administrator has already run `--typescript`. No sudo rules change. From then on, `sudo -n /usr/local/sbin/parallax-phase0 refresh` builds the Node worker from main. The repository, commit selection and build recipe are outside the caller’s control. A change to the Dockerfile still needs administrator review and reinstallation. `--restore-worker` reverts both the runtime and the refresh recipe.

### Check shared AI capacity on the VPS

When the preview, TypeScript test worker and host diagnostics share one account, count all three ledgers before any live Codex test. Build the [server tools](server/README.md#build-and-test) on the VPS with Node 24. From the repository root, set `host_db` to the existing SQLite file used for host diagnostics.

```bash
node desk/server/dist/test/vps.js --host-db "$host_db"
node desk/server/dist/test/vps.js --host-db "$host_db" --wait --reserve 11
```

The first command only reports usage. The second checks the current TypeScript worker and its login, then runs one structured answer and one web search when the smallest configured limit allows both. The example leaves 11 calls for the live desk. Choose the reserve according to expected traffic. The program recounts before each call and reports the final total. It checks capacity every 30 minutes for up to 26 hours. Use `--run` instead of `--wait` to exit immediately if capacity is insufficient. A failed test ends the run. Never run another diagnostic alongside it.

These are independent snapshots. The preview can still spend capacity between readings. The check cannot enforce a global limit or include additional hosts. It never starts a load, a sequential probe or a deployment.

### Local refresh and live checks

To refresh the pinned image after reviewing a local change, run `sudo /bin/bash deploy/install-phase0.sh --refresh-image`. This builds and smoke-tests the image before switching future checks. It keeps the same credentials, links, run IDs, usage history and sudo policy. It leaves the preview and any running sequential probe on their existing images. Finish load and recovery tests before refreshing.

Only the usage snapshot mounts preview data. Its mount is read-only and networking is disabled. The other commands use separate test volumes. Follow the account and usage instructions below before live work. For initial provisioning an administrator can run `sudo /bin/bash desk/phase0.sh login` and `sudo /bin/bash desk/phase0.sh monid` privately from the reviewed checkout. Neither command is in the passwordless policy.

After provisioning, use `sudo -n "$helper" ACTION` with one of these actions. No extra arguments are accepted.

| Action | Purpose |
| --- | --- |
| `status`, `search`, `ai`, `web` | Check the isolated Codex login, Monid search, structured answer (also web on Kotlin), or web alone |
| `probe`, `load` | Run the approved sample sequentially or load four stories and two questions |
| `stats`, `top` | Sample resources, process IDs and names for the isolated worker |
| `recovery`, `interrupt` | Start a separate load, interrupt only that recovery container from a second terminal, then repeat `recovery` to resume |

Each installation has one load and one recovery run. Repeating a completed run verifies replay. To revoke access, remove `/etc/sudoers.d/parallax-phase0-refresh` if enabled and `/etc/sudoers.d/parallax-phase0` as administrator and run `sudo visudo -c`. For a fresh installation, also remove `/usr/local/sbin/parallax-phase0` and the private `/usr/local/libexec/parallax-phase0` directory after the worker exits. Keep the volumes so the account ledger survives.

## Without accounts

```bash
desk/phase0.sh check
desk/phase0.sh usage
desk/phase0.sh read ~/links.txt
```

`check` builds the pinned CLI and the application, runs the desk test suite and opens and reopens SQLite without network access in the read-only runtime. The repository-root context admits only the desk build inputs and seven Android sources. CI also tests key provisioning using a dummy value on a disposable runner. The complete Gradle suite, including the three shared Android test files, runs with `cd desk && ./gradlew test` in a full checkout.

`read` takes ten distinct public HTML article URLs, one per line. It reports only ordinals, outcomes and elapsed times. No account, rendering service or search is used. This measures direct access only. Keep the file and all probe output outside Git.

## With accounts

1. Stop the PC desk and leave it stopped during live runs. Check the PC, Phase 0 and any active preview ledgers before and after the run. On the PC use `desk/parallax phase0 usage`. On the VPS use `desk/phase0.sh usage` for the isolated test ledger and `desk/phase0.sh preview-usage` for the running preview. The latter reads a single SQLite snapshot with the preview volume mounted read-only and no network or credential mounts. It requires Docker access and the current Phase 0 image. Each ledger is independent. If recent usage cannot be reconciled, allow a full 24-hour quiet window before switching hosts. Confirm the daily limits match. A new ledger uses the defaults.
2. Run `desk/phase0.sh login` interactively over a private terminal and complete device sign-in. Use the dedicated Docker volume. Never import the PC session. Run `desk/phase0.sh monid` and enter the key at the hidden prompt. It is written to a private configuration volume and mounted read-only during tests. Never paste credentials into Compose, a build or a log.
3. Run the checks below. Each invocation creates a fresh container. The fixed container name prevents two script invocations from using the same credentials concurrently. The desktop defaults are unchanged.

```bash
desk/phase0.sh status
desk/phase0.sh search
desk/phase0.sh ai
desk/phase0.sh probe ~/links.txt
desk/phase0.sh load ~/links.txt trial1
desk/phase0.sh usage
```

`search` checks Monid alone with one fixed public query. It uses the normal price and quota checks and requires a usable result. `monid` only installs the key. On TypeScript, `ai` checks one structured answer and `web` separately verifies one web search. On Kotlin, `ai` runs both checks and `web` repeats only the search. The image includes both the Codex CLI and its matching `codex-code-mode-host` executable. The desk requires a completed web search event before accepting search responses. The diagnostic also requires a usable page. If the CLI omits that event the search remains unverified. Neither diagnostic prints result URLs.

The sequential probe stores results under `/data/results-*` in `parallax-phase0-data`. It may print private details. Compare the original ten inputs against the [plan](../docs/plans/backend-split.md) only if available. Label any replacement sample separately. A direct read alone cannot pass the probe.

The test container has the same 1.5 CPU and 3 GiB limits as the preview. The load run queues the first four links and two urgent questions about an invented source. It logs the task name, queue time and completion latency. Both questions must return answers supported by the fixture. Each run name has a separate SQLite file. For the restart test use a fresh name, wait for work to begin and run `docker kill parallax-phase0-run` from another terminal after checking the container name. Repeat the same load command and name to resume. A completed run should cause no further submissions. Compare call counts before and after. An interrupted external call can be charged twice.

Watch `docker stats parallax-phase0-run` and `docker top parallax-phase0-run -eo pid,comm` during the load run. Only one Codex process should be active. On cgroup v2 the script also prints the container memory peak in bytes, cumulative CPU time in microseconds and OOM events on normal exit. Collect these separately from build usage.

Repeat `status` and `ai` after natural credential renewal and another container recreation. Verify the renewal timestamp privately. Record only the outcome, no credentials. Until renewal has actually occurred, this check remains pending.
