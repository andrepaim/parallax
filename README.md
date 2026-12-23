# Parallax for Android

Share an article and tap a highlighted sentence to see how other publishers describe the same event. Follow a link to the original or ask a question about the saved reporting. Parallax runs on Android 10 or later without a Parallax backend.

[Product journal](journal.html) · [Reader brief](brief.md) · [Device checks](android/acceptance.md) · [Source attribution](android/app/src/main/java/dev/parallax/app/account/ATTRIBUTION.md)

## Try the alpha

1. Install the debug APK or open the `android/` directory in Android Studio and run the app. Tap **Explore** for a fictional story that works offline. Compare the $2 million prediction with the council's spending limit.
2. Share a public news link as plain text, or paste it. Choose **Read article**. The app contacts the publisher directly. If extraction fails, you can paste a headline and an excerpt you have permission to use. Pasted text is marked as unverified.
3. Choose **Connect** to authorize ChatGPT through your browser. Return to Parallax, choose **Compare sources**, and confirm. This uses your subscription allowance. Keep reading while the app searches, downloads reports and compares them. **Cancel** stops the current operation.
4. Open **Overview** for claim navigation, source links and coverage notes. Select an underlined claim in **Article** for passages in context. Use **Add source URLs** to supply other coverage manually. This skips discovery, fetches the supplied links and rechecks them alongside existing matches. **Compare again** starts a fresh search.
5. **Ask** returns passages from the saved reporting or says when the available text cannot answer. The example uses a small offline keyword matcher. For live stories ChatGPT selects sentences. Neither path generates new quotes.

## What leaves your device

- Reading sends requests to the linked publisher and redirects. Use public news URLs only. The reader upgrades HTTP to HTTPS, rejects local addresses, removes common tracking fields and limits each HTML response to 2 MiB. Subscription markers, some scripts and publisher blocks can prevent extraction.
- Connecting uses browser authorization, a temporary loopback callback and an Android Keystore protected session. Parallax uses its own storage. Choose **Account → Disconnect** to clear the connection. Account access, models and availability depend on the subscription provider. This alpha adapts the subscription integration used by DistillPod and Libretto. Verify provider requirements before distributing it.
- Comparing sends a bounded search query with event details and a URL without query parameters or its hostname. The phone retrieves candidate pages. A separate request sends titles, publisher names, dates and article excerpts to OpenAI. Asking sends the question and excerpts. The app requests no response storage. No app-operated server or embedded API key is required.
- The latest 30 stories and their extracted passages live in the app's private SQLite database. Device backup is disabled. Disconnecting leaves the reading history intact. Use **Remove** on the home screen to delete a saved copy. Rereading an updated URL preserves the version tied to a saved comparison. Remove it first to replace it. Questions and answers are transient.

## Coverage and limits

A single search asks for up to eight English or Portuguese reports about the exact event. The reader fetches up to 12 candidates, three at a time. It groups by publisher domain and filters substantial text overlap before reviewing up to eight additional publishers. A shared wire source or translation can still slip through. The model judges event matches and relationships. The app validates sentence indices and displays text from the corresponding extracts. Labels can be wrong. A missing passage means only that it was absent from the text reviewed. No label establishes truth or independent confirmation.

The article view retains up to 160 sentences and 24,000 characters per story or source. Comparison reviews up to 80 sentences and 10,000 characters per article, identifying up to 12 claims. Ask has a separate excerpt budget. Long articles, paywalls, cookie prompts and JavaScript pages can reduce coverage. This is an English interface with English and Portuguese search prompts.

### Discovery study

On 23 December 2026 a test harness called DistillPod's installed Android search gateway for 30 selected readable news articles from G1, Folha and BBC. All searches returned citations. After separate host extraction and review, 22 had at least three other readable publishers on the event, 25 had at least two. Median search time was 34.2 seconds, excluding article downloads and comparison.

A separate JVM replay of the app's Kotlin reader opened 21 of the 30 originals and 105 of 119 previously accepted links with at least 800 characters. All nine Folha originals triggered access restrictions. For 15 stories it could read both the original and at least three accepted citations. These are sample-specific access results. They exclude new model decisions and manual text entry. No claim-accuracy rate was measured.

## Build and verify

Use JDK 17 and Android SDK platform 36. Set ANDROID_HOME or create android/local.properties with sdk.dir. From the repository root run

```sh
cd android
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest  # use a dedicated emulator
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The tests use fixtures and require no account. Run instrumentation outside an active browser sign-in because Android restarts the target app.

### Pronto reference reader

Pronto defines the portable selection state, typed example, markup, style and test contract in the repository root. Jetpack Compose implements Android navigation and the device-specific effects. The browser target runs the interactive example. Only Android handles live searches and accounts.

With mise available, run the pinned Sayt wrapper in the repository root. Review the checked-in mise configuration before trusting it.

```sh
./saytw setup
./saytw doctor
./saytw generate
./saytw lint
./saytw build
./saytw test
./saytw integrate@host
./saytw launch@host
./saytw launch@host --down
```

The host route requires the tools in .mise.host.toml. Install them using `MISE_ENV=host mise install --locked` after setup. Follow the local URL printed by launch. No deployment is required. The generated CD workflow is for the reference site. Avoid pushing release tags unless publishing that site is intended.

Edit reader/edition.json, then export the validated example before regenerating. The test suite checks parity with the Android asset.

```sh
./saytw --script tools.nu cue export . -e edition --out json > android/app/src/main/assets/edition.json
```

### Live walk

With Playwright Core and Chromium installed, run `node tests/walk.cjs http://localhost:PORT/` against the URL printed by the host launch. An optional second argument names a screenshot directory. The script checks all three claims and the return to routes on four viewport sizes.

## License

GPL-3.0-only. See [LICENSE](LICENSE) and the source attribution linked above.
