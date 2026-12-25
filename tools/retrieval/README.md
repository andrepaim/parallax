# Topic retrieval benchmark

Run from `tools/retrieval` with Python 3.11+, Bash, JDK 17+ and the Android SDK used by the app. Python uses the standard library. The JVM reader uses the debug classes and libraries resolved by Gradle. The [protocol](../../docs/plans/topic-discovery-rfc.md#8-retrieval-test-pilot-and-decision-criteria) defines the selection rules.

## Offline checks

```sh
python3 -m unittest -v
python3 verdict.py ../../docs/plans/retrieval-2026-12-25
```

The snapshot test rebuilds event counts and the provisional verdict from ranked annotations. Live search results will change.

## New collection

1. Review [topics.csv](topics.csv) first. Freeze case IDs, scope, languages, regions, inclusive publication dates, critical records, spend and latency ceilings before collecting. Use a fresh directory per round. Never pool repeats.
2. Verify that the provider terms allow the intended retrieval and temporary local review. Use a private directory outside Git. The run contains third-party URLs, article text and public social excerpts. Protect it and remove temporary material after review. Keep credentials in the environment. Restrict the HTTP secret `MONID_API_KEY` to `api.monid.ai`.
3. Check available quotas including other clients. A run makes three Monid inspections and up to 40 searches. TinyFish gets two pages per topic and SFT gets one per network. Inspect must report USD 0 per call on the exact routes. There is no paid fallback. Confirm the current offer can accommodate 20 news and 20 social calls. The collector stops on unknown cost or authorization failure, skips a rate-limited group, and never retries or overwrites a run. Review partial runs before considering another collection.

```sh
(cd ../../android && ./gradlew :app:compileDebugUnitTestKotlin)
run="$(mktemp -d)/trial"
python3 collect.py --run-free "$run"
python3 retrieve.py "$run"
python3 score.py "$run"
```

The reader uses three workers, the app's public URL checks, OkHttp settings, publisher grouping and Kotlin ArticleText extractor. Fetching requires public DNS and HTTPS. In a managed environment where a trusted HTTP CONNECT proxy performs public destination checks, set `TRUST_PUBLIC_PROXY=1` with `HTTPS_PROXY` pointing to that proxy and configure JVM trust for its CA. This delegates DNS filtering to the proxy. Never enable this on an untrusted proxy. TLS verification stays enabled. The reader strips the Monid variable, checks every redirect, limits HTML to 2 MiB and skips PDFs. Re-running retrieve skips existing outcomes, including errors. Avoid concurrent writers.

## Paired ChatGPT collection

For a new paired run, build and install debug and Android test APKs on a dedicated test device with adb. Sign in through the debug app, check the selected model and close any active investigation. The device needs the same clock as the host. Review the 20 additional ChatGPT requests and allowance impact before opting in. No ChatGPT tokens leave the device.

```sh
(cd ../../android && ./gradlew :app:installDebug :app:installDebugAndroidTest)
# After connecting ChatGPT in that debug app, use this in place of the collection command above.
python3 collect.py --run-free --paired-android "$run"
```

For calibration, append `--trial-round 1`, `--trial-round 2` or `--trial-round 3` to the collection command, using separate directories. Each invocation runs only Copom and Pix. Round 2 reverses the first provider, while the merge order remains fixed. Run all three inside one hour. Compare news IDs and adjudicated event sets by cutoff and social native IDs before deleting raw data.

The device test skips ordinary instrumentation runs. It calls Account.research twice with the same question, scope and request for up to 20 citations. Repeats may overlap. The two calls match the TinyFish page budget. Capture includes ordered WebAnswer link metadata, topic, model and timing. Uncited consulted pages and subscription usage are unavailable from WebAnswer. Gateway request retries or model refreshes are outside the logical search count. A missing connection stops an opted-in paired run. Do not pair old results with a new search.

The harness alternates provider order by topic, limits each list to 20 distinct URLs, consumes duplicate turns, and builds D only for four successful calls within an hour. The ranked ledger retains A and B positions by shared ID. The comparison file shows event and primary-record gains and losses against each input. A lost critical record at 10 or 20 blocks replacement of a viable baseline.

## Review and score

Use `template.csv` as a starting point for a private `review.csv`. Shuffle and inspect the article IDs independently of provider ranks. Article files are keyed by ID. For social entries use `retrieve.social_id(route, native_id)` against the raw route files. A second reviewer should settle disputed classifications. Retain just the permitted audit fields.

- Write a reason for every adjudicated item, including exclusions. Leave event blank for unrelated, undated, out-of-window or ambiguous items. For a focused case assign an event only to the intended occurrence. Use one principal event per article in this version.
- For relevant news give a stable event ID. Assign an origin only for attributable reporting. Copies share an origin and report. Report defaults to origin. Use distinct report IDs for independently written reports that rely on a common origin. Count a critical document only after opening and matching it to an exact entry in the topic's pipe-separated critical list.
- Review social results separately. The scorer uses UTC publication dates and collapses matching IDs and repeated normalized text in each list. Assign the same short lead ID across networks for the same incremental claim. Verify the underlying evidence before recommending inclusion. Leave unreviewed leads blank.
- Run `python3 score.py "$run"` again and then `python3 verdict.py "$run"`. Inspect calls, news, scores, social and, when paired, comparison CSV files. Review sheets are keyed to the run. A changed candidate set can invalidate existing labels. Never reuse annotations blindly.

A blank coverage decision indicates incomplete review or a partial route. Absent lanes have no score. API seconds are observed, with the slower input used for the combined replay. Serial times model both search calls followed by one fetch per distinct candidate in order. They exclude merge CPU time, user review and app rendering. Cutoffs reuse calls and pages. Sum charges only from calls.csv. Verdict checks the 7/10 and 4/10 coverage rules, leaving permissions, timing, incremental value, critical records and final routing to the reviewer.

## WSL diagnostic for Copom and Pix

Run the Kotlin reader build above. No device is needed. Use a private temporary directory outside Git and a virtual environment with Python 3.11+ and `pypdf==7.4.2` for the forum slides. Keep one line `MONID_API_KEY=...` in `~/.config/parallax/retrieval.env` with mode 600. Never source this file or place the key in a command.

Ask Codex to search twice per topic. Save a JSON object with keys `copom` and `pix`, each with two objects containing the exact `query` starting with the frozen phrase, ISO timestamp `start` with offset and ordered `urls` (1–20 public HTTPS links). Preserve the modifiers and disclose manual selection. Submit within one hour. Check the quota first. Capture makes one inspection and up to four free news requests.

```sh
trial="$(mktemp -d)"
python3 wsl.py capture "$trial/live" --codex "$HOME/codex.json" --run-free
python3 wsl.py rank "$trial" --live "$trial/live"
```

To replay exports use `--saved /private/parallax-lab-*.json` with or without `--live`. Rank shares one JVM read per canonical URL across trials, keeps each list separate and removes temporary bodies on exit. Add `--keep-cache` to retain the private articles directory for temporary review. For an existing complete reader and BCB cache use `--offline-cache /private/articles`. Review `index.html` locally. The private `report.json` retains the URLs, ranks, title, screening decisions and record verification outcomes. Delete private outputs after review.

This is a [calibration exercise](../../docs/plans/wsl-retrieval.md). Manually selected Codex results and event-specific rules cannot qualify a provider for other topics.
