# Parallax for Android

Share an article and open Compare to see how other publishers describe the same event. Follow a link to the original or ask a question about the saved reporting. Parallax runs on Android 10 or later without a Parallax backend.

[Product journal](journal.html) · [Reader brief](brief.md) · [Device checks](android/acceptance.md) · [Source attribution](android/app/src/main/java/dev/parallax/app/account/ATTRIBUTION.md)

## Try Parallax 0.4

1. [Download the signed Android alpha](https://github.com/andrepaim/parallax/releases/tag/android-v0.4.0-alpha.1) or run the `android/` project in Android Studio. Tap **Explore a sample story** for an offline walkthrough. Compare the $2 million prediction with the council's spending limit.
2. Share a public news link as plain text, or paste it. Tap the arrow in the link field. The app contacts the publisher directly. If extraction fails, you can paste a headline and an excerpt you have permission to use. Pasted text is marked as unverified.
3. Choose **Account → Connect ChatGPT** to authorize ChatGPT through your browser. Return to Parallax after approval. If you left before approving, choose **Reopen browser** to resume or **Cancel sign-in** to start again. Once connected, open **Compare**, choose **Compare sources** and confirm. This uses your subscription allowance. Keep reading while the app searches, downloads reports and compares them. **Cancel** stops the current operation.
4. Open **Overview** for claim navigation, source links and coverage notes. Select a claim in **Article** to open its evidence in **Compare**. Return to **Article** to continue where you left off. Use **Add source URLs** or **Add sources** to supply other coverage manually. This skips discovery, fetches the supplied links and rechecks them alongside existing matches. **Compare again** starts a fresh search.
5. **Ask** returns passages from the saved reporting or says when the available text cannot answer. The example uses a small offline keyword matcher. For live stories ChatGPT selects sentences. Neither path generates new quotes.
6. Tap an underlined name or concept in **Article** to see mentions and jump between them. For real stories, choose **Search the web** for a short introduction with linked sources. Check that the sources identify the right person or organization. **Overview** lists the names and shows **What else was reported?** with additional passages from other reports. Local detection uses English and Portuguese patterns. A comparison can refine the names and aliases. Both can miss or misidentify people.
7. Tap **Aa** to adjust the text size. Hold a sentence to explain it or choose **Explain a passage** in the reading menu. Choose English or Portuguese and optionally **Simpler wording**. The AI explanation is a reading aid and can be wrong. The example has offline explanations.
8. If the body is restricted, use the publisher button to sign in at the publisher or open **Compare** and choose **Find accessible coverage** to look for other reports. Enter the headline if needed. Parallax cannot use your publisher login. It displays only passages from accessible matches and makes no claims about what the unavailable body says or omits.

## Settings

Open the gear on Home or choose **Reading options → Settings** in a story. Changes are saved on this device.

- **ChatGPT account** opens the connection controls. While connected, opening Settings refreshes your available models. **Refresh models** checks again without sending an article.
- **AI model** applies to new requests for discovery, comparisons, web background, questions and explanations. **Automatic** uses the first model on your plan’s list. Choose a specific model to prefer it. If it disappears, Parallax names the substitute and keeps your preference in case it returns. Disconnecting clears the list and retains your preferences.
- **Reading** sets article text size and defaults for explanation language and simpler wording. **Aa** also saves text size. Device default chooses Portuguese for a Portuguese device language and English otherwise. Changes made in the explanation sheet apply only to that passage.

## What leaves your device

- Reading sends requests to the linked publisher and redirects. Use public news URLs only. The reader upgrades HTTP to HTTPS, rejects local addresses, removes common tracking fields and limits each HTML response to 2 MiB. Subscription markers, some scripts and publisher blocks can prevent extraction.
- Connecting uses browser authorization, a temporary loopback callback and an Android Keystore protected session. Parallax uses its own storage. Choose **Account → Disconnect** to clear the connection. Account access, models and availability depend on the subscription provider. This alpha adapts the subscription integration used by DistillPod and Libretto. Verify provider requirements before distributing it.
- Comparing sends a bounded search query with event details and the public URL without query parameters or its hostname. Pasted copies use only the hostname as the URL reference. The phone retrieves candidate pages. A separate request sends titles, publisher names, dates and article excerpts to OpenAI. For a restricted original, only the headline, publisher, date and public description are used to match accessible reporting. Asking sends the question and excerpts. Confirming an explanation sends the selected sentence and at most one neighboring sentence on each side. Tapping a name is local. Choosing **Search the web** sends the term and up to 320 characters from its sentence to ChatGPT for a search. The result stays separate from the saved reporting. The app requests no response storage. No app-operated server or embedded API key is required.
- The latest 30 stories and their extracted passages live in the app's private SQLite database. Device backup is disabled. Disconnecting leaves the reading history intact. Choose **Remove** from an article’s menu on the home screen to delete a saved copy. Rereading an updated URL preserves the version tied to a saved comparison. Remove it first to replace it. Questions, answers, explanations and web background are transient.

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

The tests use fixtures and require no account. The manual [Android device checks](.github/workflows/android-device.yml) workflow runs the Compose suite on API 29 and 35. Run instrumentation outside an active browser sign-in because Android restarts the target app.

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

With Playwright Core and Chromium installed, run `node tests/walk.cjs http://localhost:PORT/` against the URL printed by the host launch. An optional second argument names a screenshot directory. The script checks all three claims, explanations, entity context, additional coverage, the subscription example and the return to routes on four viewport sizes.

## Android prereleases

The [Android release workflow](.github/workflows/android-release.yml) publishes signed alpha APKs to [GitHub Releases](https://github.com/andrepaim/parallax/releases). Android tags start with `android-v`. A plain `v` tag triggers the separate Pronto Pages workflow.

1. Set a higher `parallaxVersionCode` and a new `parallaxVersionName` in [android/gradle.properties](android/gradle.properties). Write notes in `docs/releases/<version>.md`. Commit and push the changes to main.
2. Tag the main commit using the version in those properties. This command starts publication.

```sh
version=$(sed -n 's/^parallaxVersionName=//p' android/gradle.properties)
git tag -a "android-v$version" -m "Parallax $version"
git push origin "refs/tags/android-v$version"
```

3. Check the workflow run. It tests and lints the release variant, builds an unsigned APK, then verifies the manifest, aligns and signs the APK in a separate job. The release includes the signed APK, corresponding source archive and SHA256SUMS. Download all three files into a clean directory and run `sha256sum -c SHA256SUMS`. Rerunning a job can complete a draft. A published release is left unchanged.

The `alpha-release` GitHub environment allows `android-v*` tags. Its encrypted secrets are `ALPHA_KEYSTORE_BASE64` (PKCS12 with alias `parallax-alpha`) and `ALPHA_KEYSTORE_PASSWORD` (the same password for store and key). Retain a private backup outside the checkout. Future updates require the same signing identity. The SHA-256 fingerprint is pinned in [the signing script](tools/sign-android-release.sh).

The release package is `dev.parallax.app`. Current debug builds install separately as `dev.parallax.app.debug`. The original local prototype used the release package with a different certificate. Preserve wanted links before removing that prototype, as Android deletes local data on uninstall.

## License

The bundled [Inter and Newsreader fonts](android/app/src/main/assets/licenses/) use the SIL Open Font License. The app uses GPL-3.0-only. See [LICENSE](LICENSE) and the source attribution linked above.
