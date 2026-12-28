# Desk on a VPS · feasibility checks

Run these commands on the Docker host from a clean checkout at the repository root. Nothing publishes a port. The image uses UID 10001 and the script supplies writable temporary space for SQLite and the CLI. Use a Linux host with Docker BuildKit and Bash.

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

`search` checks Monid alone with one fixed public query. It uses the normal price and quota checks and requires a usable result. `monid` only installs the key. `ai` checks a structured answer followed by a web search. Use `desk/phase0.sh web` to repeat just the Codex search. The diagnostic requires a completed web search event and a usable page. If the CLI omits that event the search remains unverified. Neither diagnostic prints result URLs.

The sequential probe stores results under `/data/results-*` in `parallax-phase0-data`. It may print private details. Compare the original ten inputs against the [plan](../docs/plans/backend-split.md) only if available. Label any replacement sample separately. A direct read alone cannot pass the probe.

The test container has the same 1.5 CPU and 3 GiB limits as the preview. The load run queues the first four links and two urgent questions about an invented source. It logs the task name, queue time and completion latency. Both questions must return answers supported by the fixture. Each run name has a separate SQLite file. For the restart test use a fresh name, wait for work to begin and run `docker kill parallax-phase0-run` from another terminal after checking the container name. Repeat the same load command and name to resume. A completed run should cause no further submissions. Compare call counts before and after. An interrupted external call can be charged twice.

Watch `docker stats parallax-phase0-run` and `docker top parallax-phase0-run -eo comm` during the load run. Only one Codex process should be active. On cgroup v2 the script also prints the container memory peak in bytes, cumulative CPU time in microseconds and OOM events on normal exit. Collect these separately from build usage.

Repeat `status` and `ai` after natural credential renewal and another container recreation. Verify the renewal timestamp privately. Record only the outcome, no credentials. Until renewal has actually occurred, this check remains pending.
