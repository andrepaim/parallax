# Parallax Lab on the USB-connected Galaxy S22

## Repeating the trial

The [25 December trial](docs/plans/paired-s22-2026-12-25.md) completed three rounds. Keep new runs independent of those results and the [ten-topic Monid screen](docs/plans/retrieval-2026-12-25/README.md).

Use an owner-authorized test device. Read `AGENTS.md`, check `git status -sb` and preserve local changes. The owner handles USB trust, login, key entry and each displayed run consent on the phone. Never request a secret in chat or a shell.

**Use the standalone Lab APK.** It has a separate package, `dev.parallax.app.lab`, and private account storage. The ordinary Parallax app, its sign-in, saved articles and settings must stay intact. Do not uninstall apps, clear data, change security policy, enable network ADB, publish a release or merge to main. The lab build uses a local debug signing key. Keep the same signing key for updates. No production signing material is needed.

## 1. Find the phone from WSL

Use Bash in the repository root. Prefer Windows adb.exe when Windows owns USB. This requires WSL Windows interop. Avoid mixing Linux and Windows ADB servers. A USB connection alone does not give the cloud workspace access to the phone.

```bash
set -euo pipefail
repo="$(git rev-parse --show-toplevel)"
cd "$repo"
adb="$(command -v adb.exe || true)"
if [[ -z "$adb" ]]; then
  localappdata="$(powershell.exe -NoProfile -Command '$env:LOCALAPPDATA' | tr -d '\r\n')"
  adb="$(wslpath -u "$localappdata")/Android/Sdk/platform-tools/adb.exe"
fi
test -f "$adb"
"$adb" version
"$adb" devices -l
```

If missing, check the user's Android SDK location, or download [Google's Windows platform tools](https://developer.android.com/tools/releases/platform-tools) and use their adb.exe from a Windows folder. If the device is already passed through to Linux, use Linux `adb` and Linux paths instead. If the list is empty, check the data cable, phone unlock, Developer options → USB debugging and Samsung's Windows USB driver. If unauthorized, have the owner accept the matching RSA prompt on their own phone. Verify the selected device is an S22, typically SM-S901, SM-S906 or SM-S908. If several devices appear, select only the intended S22 by serial. Do not publish its serial.

```bash
# With a single authorized USB device
device=(-d)
# For multiple devices use device=(-s "$selected_serial") after identifying the S22.
"$adb" "${device[@]}" shell getprop ro.product.model
"$adb" "${device[@]}" shell getprop ro.build.version.release
"$adb" "${device[@]}" shell pm list packages dev.parallax.app
```

## 2. Build and check the isolated APK

Use a **Linux** JDK 17 or 21 and Linux Android SDK inside WSL for Gradle, even when adb.exe handles USB. Check `JAVA_HOME`, `ANDROID_HOME` and any existing `android/local.properties`. This project uses platform android-36 and build tools 35.0.0. Install missing components via the Android SDK manager if needed. Do not put keys in Gradle, Git, the APK or shell history.

```bash
cd "$repo/android"
./gradlew -PretrievalLab :app:testLabUnitTest :app:assembleLab
apk="$repo/android/app/build/outputs/apk/lab/app-lab.apk"
tools="$ANDROID_HOME/build-tools/35.0.0"
"$tools/apksigner" verify "$apk"
"$tools/aapt" dump badging "$apk" | grep -E '^(package:|launchable-activity:|application-label:)'
unzip -p "$apk" assets/topics.csv | cmp - "$repo/tools/retrieval/topics.csv"
cd "$repo/tools/retrieval"
python3 -m unittest
cd "$repo"
```

Expect package `dev.parallax.app.lab` and launcher `dev.parallax.app.lab.LabActivity`. Do not install the instrumentation APK or a release APK. If using the APK the user downloaded from the chat, point `apk` at that file and verify it first. Avoid switching signing keys between the cloud and local builds.

## 3. Install, launch and verify

For Windows ADB, stage the APK in Windows TEMP so adb.exe receives a native path. The temporary folder belongs only to this install.

```bash
win_temp="$(powershell.exe -NoProfile -Command '$env:TEMP' | tr -d '\r\n')"
stage="$(mktemp -d "$(wslpath -u "$win_temp")/parallax-lab.XXXXXX")"
cp "$apk" "$stage/app-lab.apk"
"$adb" "${device[@]}" install -r "$(wslpath -w "$stage/app-lab.apk")"
rm "$stage/app-lab.apk"
rmdir "$stage"
"$adb" "${device[@]}" shell pm path dev.parallax.app.lab
"$adb" "${device[@]}" shell am start -W -n dev.parallax.app.lab/dev.parallax.app.lab.LabActivity
"$adb" "${device[@]}" shell pidof dev.parallax.app.lab
```

For Linux adb with a Linux-attached device replace the staging block with `"$adb" "${device[@]}" install -r "$apk"`. On signature conflict stop and explain which Lab build is installed. Do not automatically remove it. If launch fails, inspect only relevant redacted crash information. Verify the Compare searches screen appears. Stop collecting screenshots, UI dumps or logcat before credentials or browser sign-in appear. Never capture a sign-in URL, key, token, keyboard, or the owner's unrelated data.

## 4. Live two-topic trial

1. Have the owner tap **Connect ChatGPT**, approve in their browser and return to **Parallax Lab**. It reuses the existing OAuth flow but needs its own sign-in. Confirm a model is listed. Refresh models if necessary.
2. Use **Copom + Pix**, **Round 1** and keep **Check article readability** enabled. The owner enters a dedicated [Monid API key](https://app.monid.ai/access/api-keys) in the masked field on the phone. Cloud HTTP secrets are unavailable on the device. The key is transient. Do not pass it through adb, a screenshot, chat or a file.
3. Have the owner tap **Review 2 topics** and review the exact queries and dates before **Run test**. Each round uses four ChatGPT requests against their subscription, four free TinyFish searches and one pricing inspection, plus at most 80 public article fetches. No social or paid searches. If price or charge is uncertain, stop and check usage before retrying.
4. Keep the lab visible on a stable connection. Watch for progress, cancellation or a safe error message. Each topic displays ChatGPT, TinyFish and combined readable and distinct counts. Results are held in memory. If interrupted, save completed pairs first. Avoid rerunning completed work without accounting for new calls.
5. Tap **Save results**, choose the phone's **Downloads** folder and retain the generated filename. Save each round before starting another. Exports include URLs and public queries, model, timings, rankings and access status. They exclude account credentials, raw AI answers and article text. Treat the export as private and review before sharing.
6. For the RFC repeatability check run rounds 2 and 3 separately within an hour after the owner confirms each run. The first provider switches in round 2. Merge order stays fixed. Confirm the model stays the same. All 10 topics is a separate optional series with 20 ChatGPT requests, 20 free news searches, one inspection and up to 400 article fetches. Leave that series for after the paired smoke test.

If only Copom completed, save that export first. For a fresh Pix pair, select **Retry Pix only** with the same round, model and readability setting. The owner reviews **1 topic** and approves two more ChatGPT requests, two free TinyFish searches, one price check and up to 40 article fetches. Account for the interrupted calls separately. Save the retry under its generated name. Pass both files to `phone_report.py` alongside the other rounds. The reader checks the pair order and rejects missing, overlapping or mismatched results. Keep the entire series within the original hour.

Lab keeps the first 32 citation annotations in text order when a completed ChatGPT response has 33–64. A page with a truncated list records the excess count in `omittedCitations`. Report this alongside the measured counts. The 20 distinct candidate limit per provider is unchanged.

## 5. Retrieve and evaluate the results

List only the lab's exports. Pull each selected file to a private directory outside Git. In WSL with Windows adb.exe use a Windows destination path. Avoid reading unrelated downloads.

```bash
"$adb" "${device[@]}" shell 'ls -1 /sdcard/Download/parallax-lab-*.json'
# Set name to the exact basename the owner just saved.
[[ "$name" =~ ^parallax-lab-[0-9]+\.json$ ]]
stage="$(mktemp -d "$(wslpath -u "$win_temp")/parallax-report.XXXXXX")"
"$adb" "${device[@]}" pull "/sdcard/Download/$name" "$(wslpath -w "$stage/$name")"
private="$(mktemp -d)"
install -m 600 "$stage/$name" "$private/$name"
cmp "$stage/$name" "$private/$name" && rm "$stage/$name" && rmdir "$stage"
python3 "$repo/tools/retrieval/phone_report.py" "$private/$name"
```

For Linux adb use a private Linux destination directly. If Downloads is managed by a different provider, let the owner select the export explicitly. Do not erase the phone's copy. The report reader is offline. Pass every export for the three rounds, including any matching Pix retry, to compare repeatability. Keep A and B page positions for each link. Compare first 5, 10 and 20, flag short lists and report readable URLs gained or displaced by D. Inspect important primary records separately. Review article evidence, event dates, original reporting and reposts using the [RFC](docs/plans/topic-discovery-rfc.md#8-retrieval-test-pilot-and-decision-criteria). Readability alone cannot establish independent corroboration. Do not pool rounds, merge in the old Monid-only results, or declare formal provider approval from two topics.

Report device model, install and launch outcomes, tests actually run, completed topics, model, measured counts, failures and remaining blockers. Keep raw files private. If a code fix is required, make the smallest change on the test branch, run the affected tests and reinstall with the same signer. Stop at a validated test build and findings. See the [1.3 plan](docs/plans/1.3.md) for later release criteria.
