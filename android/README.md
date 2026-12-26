<div align="center">
  <img src="../docs/icon.svg" width="96" height="96" alt="Two overlapping squares in Parallax blue">
  <h1>Parallax for Android</h1>
  <p><strong>Read beyond the headline.</strong></p>
  <p>An open-source Android news reader with a ChatGPT-powered reading companion.</p>
  <p>
    <a href="https://github.com/andrepaim/parallax/actions/workflows/android-release.yml"><img src="https://github.com/andrepaim/parallax/actions/workflows/android-release.yml/badge.svg" alt="Android release workflow"></a>
    <img src="https://img.shields.io/badge/Android-10%2B-2346A3" alt="Android 10 or later">
    <img src="https://img.shields.io/badge/status-stable-2346A3" alt="Stable release">
  </p>
  <p><a href="https://github.com/andrepaim/parallax/releases"><strong>Download&nbsp;APK</strong></a> · <a href="#install">Install</a> · <a href="#try-an-example">Try&nbsp;an&nbsp;example</a> · <a href="#build-from-source">Build</a></p>
</div>

> [!NOTE]
> **This is the legacy interface.** Parallax is now a [web app that runs on your PC](../README.md). The Android app still works and its releases stay available, but no new features are planned for it. The two keep separate data.

Open a news article in Parallax. Tap a claim to compare how other publishers cover it, then ask a question and read the original passages from each source.

**Is $2 million the cost or the spending limit?** In the [offline sample](#try-an-example), the article predicts what free bus rides will cost. The council resolution says the city may spend *up to* that amount.

<p align="center">
  <a href="../docs/screenshots/article.png"><img src="../docs/screenshots/article.png" width="32%" alt="Article with a marker beside each claim and a count of the reports that agree, add context or differ"></a>
  <a href="../docs/screenshots/compare.png"><img src="../docs/screenshots/compare.png" width="32%" alt="Compare shows how three sources describe the cost, including the council’s spending limit"></a>
  <a href="../docs/screenshots/ask.png"><img src="../docs/screenshots/ask.png" width="32%" alt="Ask shows the original passages that distinguish the predicted cost from the spending limit"></a>
</p>

<details>
<summary>Watch the 16-second walkthrough · Article → Compare → Ask</summary>

<p align="center">
  <img src="../docs/walkthrough.webp" width="360" alt="A reader taps the $2 million claim, compares three reports and asks if the figure is a spending limit. The council resolution says up to $2 million.">
</p>

</details>

## Your AI reading companion

Connect ChatGPT to **explain a passage** in English or Portuguese, **look up a name** with linked web sources, or **find details** other publishers reported. Your reading history stays on your phone. Parallax has no backend of its own.

<p align="center">
  <a href="../docs/screenshots/explain.png"><img src="../docs/screenshots/explain.png" width="32%" alt="Simpler wording explains a 20% rise as 20 more Saturday rides for every 100 today"></a>
  <a href="../docs/screenshots/context.png"><img src="../docs/screenshots/context.png" width="32%" alt="Illustrative background on the James Webb Space Telescope with numbered NASA and ESA sources"></a>
  <a href="../docs/screenshots/claims.png"><img src="../docs/screenshots/claims.png" width="32%" alt="Compare starts with a short summary and a list of claims"></a>
</p>

The bus story is fictional and works offline. The middle screen shows a prepared example of a web lookup for a [NASA article](https://www.nasa.gov/news-release/president-biden-reveals-first-image-from-nasas-webb-telescope/), with sources from [NASA](https://science.nasa.gov/mission/webb/) and [ESA](https://www.esa.int/missions/about-us/directorates/science/webb/webb).

[How live requests work](#chatgpt-companion) · [What data is shared](#your-data)

## Android 2.0 preview

The [signed 2.0 alpha](https://github.com/andrepaim/parallax/releases/tag/android-v2.0.0-alpha.1) adds topic discovery to the reader. It updates the stable app in place. Android normally blocks downgrades. Uninstalling erases local data. [Read the preview notes](../docs/releases/2.0.0-alpha.1.md) before installing.

- **Explore a topic** on Home prepares a search for your review. Read the sources, check suggested events against exact passages, choose a reference and compare selected reports. Results can miss events and include unrelated articles.
- **Follow this topic** saves the check on this device. Review new searches yourself. Open **Today** for changes, or **Library → Followed topics** to pause, mute, remove or monitor a specific page.
- **Settings → Start screen** lets you opt into Today. The article field stays one tap away. Opening Today does not refresh topics.

## Install

Parallax **1.2** is available for Android 10 and later. See the [release notes](../docs/releases/1.2.0.md) for recent changes.

1. Open [GitHub Releases](https://github.com/andrepaim/parallax/releases) and select the newest stable Android release (`android-v*`). Under **Assets**, download the signed `parallax-<version>.apk`. No GitHub account is required.
2. Open the APK on your phone. If Android asks, allow your browser or file manager to install apps from this source.
3. Choose **Install** or **Update**. Install over the signed 1.0 or 1.1 app to keep your data. **Uninstalling erases local data.** If you installed the earlier unsigned local prototype with a different signing certificate, preserve wanted links before removing it.

For future updates, open **Settings → About Parallax → Check for updates**. Stable builds check GitHub for stable Android releases with an APK. Alpha builds also include preview releases. Choose **Get** to open the release in your browser. **Release notes** opens the page for your installed version. You decide when to download and install.

## Try an example

Tap **Explore a sample story** on Home. This fictional story about free Saturday bus rides works offline, without a ChatGPT account.

1. Tap “The pilot will cost the city $2 million.” **Compare** opens at that claim, with passages from three other sources. Look for “up to” in the council resolution.
2. Scroll up to **Claims** and choose **Table**. Use the arrows to find the council’s report. Tap the cost cell to inspect the spending limit, then try **Gaps only**. Bay Daily has no matching passage for the ridership estimate.
3. Choose **List** again, then open **Sources** near the end of Compare. Tap the line between The Harbor Post and Metro Ledger to see the citation and their shared owner.
4. Open **Compare → Perspectives → Voices**. Find Mayor Lena Ortiz. The Metro Ledger quotes her directly and Bay Daily paraphrases her. Tap each cell to read the exact wording.
5. In **Ask**, enter “Is $2 million the cost or the spending limit?” The sample matches keywords in the saved passages.
6. In **Article**, hold the sentence about the 20% increase and choose **Simpler wording**. Tap **Done**, then **Harbor Transit** to see where the agency appears.
7. Return to **Compare** and look under the claims at **What else was reported?** for Bay Daily’s detail about monthly passenger counts.
8. Open **Compare → Updates**. Look for the ridership correction in Timeline, then the revised cost in What changed. In Revisions, open version 2 and read its original wording.
9. Choose **Ask → Saved versions → Who reported the spending limit first?** Check the publication date against the date Parallax first saved that report.

<details>
<summary>More screenshots · Home, offline background and Settings</summary>

<p align="center">
  <a href="../docs/screenshots/home.png"><img src="../docs/screenshots/home.png" width="32%" alt="Home with a link field and the offline sample story"></a>
  <a href="../docs/screenshots/harbor.png"><img src="../docs/screenshots/harbor.png" width="32%" alt="Harbor Transit’s background and mentions in the article and other reporting"></a>
  <a href="../docs/screenshots/settings.png"><img src="../docs/screenshots/settings.png" width="32%" alt="Settings for the AI model, article text size and passage explanations"></a>
</p>

</details>

## Reading and comparing

- **Import a story.** Share a public news link from your browser as plain text, or paste it on Home. Parallax retrieves the article from its publisher. If it cannot extract the body, you can paste a headline and permitted excerpt yourself; pasted text is marked as unverified.
- **Compare sources.** After connecting ChatGPT, open **Compare → Compare sources** and confirm. Parallax searches for other coverage of the same event, retrieves candidate pages and reviews their excerpts while you read. Cancel the operation at any time.
- **Follow the evidence.** In **Article**, a line in the margin marks each compared claim, and the text under it counts the matching reports. Tap either one to open that claim in **Compare**. Compare starts with a short summary and lists every claim. Tap a claim to open or close its passages, then tap a publisher to read the report. **Evidence and gaps** explains the sourcing behind the claim and what to check next.
- **Compare perspectives.** In **Compare → Perspectives**, read headlines from at least two accessible reports. Choose **Analyze perspectives** to review what will be sent to ChatGPT. Confirm with **Send and analyze**. Saved results open offline.
- **See all claims in a table.** In **Compare**, choose **Table** to review claims and extra details across publishers. Use the arrows to move through sources on a phone. Tap a cell to inspect the saved passage or the reason there is no quote. **Gaps only** shows rows where at least one reviewed extract was marked **Not found**. The table requires a readable original.
- **Check the sources.** Open **Compare → Sources** for every publisher and its report, saved primary sources, and connections between outlets: citations, shared owners, wire credits and long runs of matching words. For a restricted story the check covers only the accessible reports.
- **Add your own sources.** Choose **Add source URLs** or **Add sources** to retrieve and compare specific coverage without repeating discovery. **Compare again** starts a fresh search.
- **Read around restrictions.** If an article is unavailable, open it at its publisher or choose **Find accessible coverage** in Compare. Parallax cannot use your publisher login and does not infer what the unavailable article says.
- **Choose when to confirm.** Before sending text to ChatGPT, Parallax explains what the request includes. Tick **Don’t ask again** to skip this step for later comparisons, searches, publisher lookups and questions. Imported PDF text always asks first. Turn **Settings → Ask before each request** back on at any time. Disconnecting ChatGPT clears the permission.
- **Adjust the page.** Tap **Aa** to change text size. Open **Settings → Appearance** to choose a light, dark or device theme and preview the article typeface, size and line spacing. You can also set explanation defaults in Settings. The reading history and comparisons stay on your phone.

### Analyze new links automatically

In **Settings → Automatic analysis**, turn on **Analyze new links** and review the tasks. All four are initially selected. Choose any combination of **Compare coverage**, **Perspectives**, **Find primary sources** and **Publisher profiles**. Perspectives requires comparison. Tap **Turn on** to allow the selected requests without confirming each step. Analysis starts off by default.

Once connected to ChatGPT, paste or share an article or X link and tap the arrow on Home. Clear **Analyze this link if new** to skip one link. Parallax checks the resolved URL against saved history and only starts a run for a new story. Reading a saved story, pasting article text, importing PDFs and opening the sample do not start a run. Restricted coverage uses only available public metadata. Unavailable X posts are skipped.

Return Home to open more links while work runs. The queue processes one link at a time during the app session. Cancel from Home or the reader. Changing the model or analysis settings, or disconnecting, stops outstanding work. Completed steps stay saved. Use the individual actions to retry a step. Questions, passage explanations, entity lookups and PDF comparisons still require your input.

Each automatic request uses your selected ChatGPT model or the available fallback and counts toward your allowance. Publisher research may run separately for the original outlet and up to eight matched publishers. The data sent for each task is described under [Your data](#your-data).

### Paste a link from X

Paste an `x.com/handle/status/…` or `twitter.com/handle/status/…` link into Home and tap the arrow. You can also share the link to Parallax from Android. Parallax asks X for the publicly embeddable text of that post. It shows the handle and available date, skips media and threads, and never signs in to X. If public text is unavailable, choose **Paste post text** to save a permitted copy marked unverified.

### Plan your reading

1. Tap the **Save article** icon while reading and choose **Reading queue**, or open **Library → Reading queue → Add articles**. Use **Read next** to move an item to the front.
2. Long-press a saved sentence or choose **Reading options → Highlight a sentence**. Save it with an optional note. Search **Library → Notebook** by phrase, publisher, title or personal note. If the sentence at that position has changed, the quote is labeled **Earlier version**.
3. In **Library → Search saved articles**, enter words or apply filters, then choose **Save search** and give it a name. **Saved searches** reruns the filters against your current library. Deleting a collection also removes its saved searches.

### Build a library

- The **Save article** icon in the reader covers bookmarks, the reading queue, collections and comma-separated tags. An article can be in several places. The icon is filled when the article is saved in any of them.
- Open **Library → New collection** and choose **Manage articles** to add saved reporting. Related stories are suggested from shared words and tags on the device. Longer articles resume at the saved scroll percentage.
- **Search saved articles** includes claims, reporting, publisher research, documents and earlier versions. Open a result to see the surrounding passage. Filter by collection, evidence, publisher, publication date or estimated English or Portuguese language. Search works offline.
- Choose **Ask across stories** inside a collection. Review the question, model and selected passages before sending. Inspect the saved quotations and dates for each answer. A large collection may only fit in part.
- Choose **Compare → Sources → Primary sources → Import PDF** in a saved story. Parallax uses Android’s picker to read up to six unencrypted text PDFs per story, each up to 10 MiB and 100 pages. It retains up to 500 passages and 32,000 characters with physical page numbers per file. Image scans need OCR elsewhere. Imported material has unverified provenance. Use **Compare PDF with story** to review the request before sending.
- Open **Research brief** in Reading options or a collection. Preview in English or Portuguese and export as PDF or Markdown. Choose **Share file** to pick a compatible Android app such as WhatsApp. Review sensitive excerpts first. Exported copies are separate from your library.

### Follow a developing story

Choose **Follow story** from the reading menu, or **Follow** in **Compare → Updates**. Followed articles appear under **Following** on Home. Checks run only when you request them. Opening a saved story works offline.

On Home, **Check followed stories** lets you select several originals to check together. Parallax contacts the selected publishers or X and skips pasted copies. This uses no ChatGPT requests. Cancelling stops the remaining checks and keeps completed updates.

**Check for developments** offers two ways to refresh a story.

- **Check original only** requests the article from its publisher. If the text changes, Parallax saves a new copy. The prior comparison and Perspectives remain available under **Revisions**. This option needs no ChatGPT account.
- **Check with ChatGPT** searches for developments, revisits previous sources and compares accessible reports. If the reporting has changed and the previous version had Perspectives, the check includes a request to refresh that analysis. Pasted text stays as supplied. The app skips fetching its original page.

**Timeline** separates publisher dates from when Parallax first saw a report in retained history. **What changed** highlights up to 12 examples between the two most recent copies, including changes to figures, new differences between reports, perspectives and explicit correction notices. Tap an example to read the saved passage. **Mark as read** clears the unread indicator on followed stories.

**Revisions** shows changed headlines and passages added or missing at the same address. Extraction and publisher access can vary. An absent report does not prove deletion. Open an earlier version to inspect its saved text, comparison and Perspectives offline.

In **Ask → Saved versions**, compare dated excerpts across the retained history. A report’s publication date can predate a later edit. An earliest date among the cited reports cannot establish who first broke the news.

### What a comparison tells you

| Label or feature | Meaning |
| --- | --- |
| **Agrees** | A reviewed excerpt expresses a similar claim. |
| **Adds context** | A reviewed passage provides additional detail or a qualification. |
| **Differs** | A reviewed passage expresses a different or incompatible claim. |
| **Not found** | The available extract does not contain a matching passage; the full article may still discuss it. |
| **Unclear** | The available text does not support a confident relationship. |
| **Not assessed** | No usable assessment was saved for this cell. Older comparisons can have fewer assessments for extra details. |
| **Original** or **Reported here** | This passage is the starting point for the row. |

These are AI-assisted judgments of the retrieved **text**, not verdicts on whether a claim is true. Reports may share the same wire source, omit context or be incorrect. Read the original sources when the distinction matters.

The table and connection checks work locally on saved reporting. A new comparison can supply more evidence for extra details. The connection checks use common English and Portuguese credit phrases and look for 14 consecutive matching words in substantial passages. This can miss paraphrases and translations or flag language from a shared public statement. A publisher count alone cannot tell you how many reporters independently verified a claim.

### How the reports tell the story

**Summary** links common ground, differences, recurring angles, individual voices and uncertainty to the saved text. Tap the publisher under an observation to check its evidence. A summary can be brief when there are few supported findings.

- **Headlines** highlights the words each title emphasizes. Open the original for context.
- **Framing** shows which passages discuss the story from economic, social, political, environmental, legal or other angles.
- **Voices** separates direct quotation, paraphrase and mention. A name can appear without the person speaking.
- **Language** highlights assertions, estimates, attributed statements, evaluations and speculation in the original English or Portuguese.

The app checks that references point to saved passages and that highlighted words occur there. ChatGPT can misinterpret a phrase, confuse speakers or miss a name. A blank result says little about the full article. The app gives no political leaning or truth score. If your set of reports changes, analyze the new comparison to get fresh evidence.

## Trace claims and publishers

Open the fictional sample to try these tools offline. Open **Compare → Sources → Primary sources**, tap the council’s spending limit and check what it adds to the $2 million claim. Back in **Sources**, under **Connections**, tap the line between The Harbor Post and Metro Ledger to inspect both the citation and the ownership disclosures.

- **Sources → Primary sources** searches for legislation, decisions, official records, research, filings, statements and interviews. Tap a match for the original claim, surrounding passage and evidence of origin. **Ask → Current story** includes saved records. Up to eight records and eight unverified links are retained per copy. Web PDFs and other unreadable results appear as leads. Import a local text PDF separately to read or compare its contents.
- Open a claim in **Compare** and choose **Evidence and gaps**. Inspect direct quotations, anonymous sourcing, secondary reporting, distinct firsthand accounts and missing support. Repeated claims can trace back to the same source.
- In **Sources**, tap a publisher and choose **Publisher profile** to research its domain. Tap an owner, parent, funding source, related outlet, country, language or policy to read the saved passage. Unsubstantiated details stay unknown. Research again to refresh the profile for this copy.
- **Sources → Connections** links publishers by citations, matching owner disclosures, agency credits and shared wording. Choose a node or line, or use the text list below the diagram. Matching wording alone cannot establish copying.
- **Evidence and gaps → What to check** suggests follow-up questions about figures, sourcing and missing perspectives. **Find more evidence** searches for the selected claim.

Document and publisher searches use your selected model when requested manually or enabled for new links. Evidence labels, gaps and connections are computed locally. The English and Portuguese checks may miss records or misread a passage. Verify the issuer, date and context of each match.

## ChatGPT companion

Choose **Account → Connect ChatGPT** and finish sign-in in your browser. If you leave before approving, use **Reopen browser** or **Cancel sign-in**. After approval, return to Parallax and look for **Connected** in Settings. If you see **Retry connection**, you can resume from the same approval. If the app lost the reply after submitting a one-time code, choose **Connect ChatGPT** for a fresh approval. Parallax has no embedded API key or app-operated server. Live requests use your account's available models and subscription allowance.

- **Ask** finds passages in saved reporting that address your question, or says the available text cannot answer. The app displays the corresponding source text instead of generated quotations.
- **Explain a passage** helps with terms or difficult sentences. Hold a sentence or use the reading menu; choose English or Portuguese and optionally simpler wording.
- **Understand an entity.** Tap an underlined name to see mentions in the article and other saved reports. Parallax recognizes names offline in English and Portuguese, groups unambiguous surnames and acronyms, and uses any names supplied by an existing comparison. Recognition can miss names or misclassify them. Choose **Search the web** for a short introduction with linked sources. Verify that the results refer to the right person or organization.
- **Choose an AI model.** In Settings, refresh your available models and select a preference; **Automatic** uses the first available model. Parallax names the fallback if your preferred model disappears and retains your choice.
- **What else was reported?** Look below the claims in Compare for extra passages from other reports.

The offline sample needs no account. AI explanations, entity matches and comparison labels can be wrong; they should not replace reading the underlying sources.

## Your data

Parallax does not operate its own server. A private SQLite database on your device holds your collections, bookmarks, tags, reading progress, saved searches, private notes, followed and organized stories, queued and highlighted stories, stories with imported PDFs and the 30 most recent other stories. Each retains its current copy and up to five previous versions with their extracted passages, comparisons, Perspectives, primary sources, unverified links and publisher findings. Removing every reason to retain a story returns it to recent articles. Removing a story deletes every retained version, highlight and personal note for it. Personal notes stay out of model requests and research briefs. The underlying article passages can still appear in both. Device backup is disabled. Choose **Remove** from a story's Home menu to delete the saved copy. Questions, answers, explanations and web background are transient.

The preview also keeps a private topic journal on this device. Each of up to 12 topics stores its question, settings, up to 40 links with titles, dates, publishers, read status and text fingerprints, and up to 12 checks. Removing a topic leaves articles you saved separately. Disconnecting ChatGPT leaves local data and approved page checks in place. Use **Stop page checks** in Library to revoke monitoring.

| Service | When Parallax connects |
| --- | --- |
| Google Trends (preview) | On confirmation, request a public feed for Brazil or the US. Google receives the region and ordinary connection metadata. |
| Publishers (preview) | Explore opens up to ten new links per search. Optional page monitoring checks one approved address per topic on an unmetered network, at most once per 24 hours. Alerts are optional. |
| OpenAI (preview) | Each confirmed topic search sends your question, filters and date range. Optional grouping sends bounded numbered excerpts from up to 20 reports. Comparison requires its own confirmation. |
| GitHub | When you choose **Check for updates**, Parallax requests the public release list. Version comparison happens on your device. No articles or account tokens are sent. |
| Publishers and public sites | To retrieve an article, candidate coverage, public record or profile source. The reader upgrades HTTP to HTTPS, rejects local addresses, strips common tracking fields and limits each HTML response to 2 MiB. |
| X | Opening a post requests its public embed from publish.x.com using the status link without tracking parameters. |
| OpenAI | To sign in, list account models, search for coverage or entity context, compare article excerpts, answer a question or explain a passage. Comparing sends event details, public URL without query parameters or hostname, and bounded extracts. Perspectives sends up to 500 headline characters and an extract of up to 80 sentences and 10,000 characters per readable report when confirmed individually or enabled for new links. Checking developments can repeat search, comparison and Perspectives requests. Primary source research sends the headline, date and up to 12 original sentences or one selected claim, then titles, domains, dates and excerpts of up to 6,000 characters per candidate from up to eight pages. Publisher research sends a domain and similar metadata with up to 4,000 characters per page from up to six pages. Questions can include matched document excerpts, including imported PDF text. A PDF comparison sends story claims and numbered excerpts. Collection questions send the question and a previewed selection of passages and source details. Asking across time sends the question, bounded excerpts, publisher names and dates from up to six versions. Explaining sends the selected sentence and at most one sentence on either side. Web entity lookup sends a term and up to 320 characters of context. |

Pasted copies use only their hostname as the URL reference. Restricted originals share only available metadata for discovery, not the missing body. The app requests no response storage. Refreshing the model list sends no article text. Sign-in uses browser authorization, a temporary loopback callback and Android Keystore-protected session storage. **Account → Disconnect** clears the connection and preserves reading history. Provider access and availability depend on your account; verify applicable provider requirements before distributing the integration.

## Coverage and limitations

Parallax looks for up to eight English or Portuguese reports about the same event, retrieves up to 12 candidates and groups them by publisher domain while filtering substantial text overlap. It reviews bounded extracts from up to eight other publishers. The article view retains up to 160 sentences and 24,000 characters; comparison uses up to 80 sentences and 10,000 characters per article and identifies up to 12 claims. Long articles, paywalls and JavaScript pages may limit coverage. The interface is English, and search prompts support English and Portuguese.

<details>
<summary>Discovery study (23 December 2026)</summary>

On 23 December 2026 a test harness called DistillPod's installed Android search gateway for 30 selected readable news articles from G1, Folha and BBC. All searches returned citations. After separate host extraction and review, 22 had at least three other readable publishers on the event, 25 had at least two. Median search time was 34.2 seconds, excluding article downloads and comparison.

A separate JVM replay of the app's Kotlin reader opened 21 of the 30 originals and 105 of 119 previously accepted links with at least 800 characters. All nine Folha originals triggered access restrictions. For 15 stories it could read both the original and at least three accepted citations. These are sample-specific access results. They exclude new model decisions and manual text entry. No claim-accuracy rate was measured.

</details>

## Build from source

Use JDK 17 and Android SDK Platform 36. Set `ANDROID_HOME` or create `android/local.properties` with `sdk.dir`.

```sh
git clone https://github.com/andrepaim/parallax.git
cd parallax/android
./gradlew assembleDebug testDebugUnitTest lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug app uses a separate application ID (`dev.parallax.app.debug`) and signs independently of the published release (`dev.parallax.app`). Tests use fixtures and require no account. Run `./gradlew connectedDebugAndroidTest` on a dedicated emulator; Android restarts the target app, so avoid running during browser sign-in. The manual [device workflow](../.github/workflows/android-device.yml) runs the Compose suite on API 29 and 35.

## Project documentation

- [Product journal](../journal.html) · [Reader brief](../brief.md) · [Design](../DESIGN.md)
- [Android acceptance checks](acceptance.md) · [Android release workflow](../.github/workflows/android-release.yml) · [Release notes](../docs/releases/1.2.0.md)
- [Source attribution](app/src/main/java/dev/parallax/app/account/ATTRIBUTION.md) · [Pronto reference acceptance](../acceptance.md)

<details>
<summary>Pronto reference reader, development checks and release process</summary>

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

### Android releases

The [Android release workflow](../.github/workflows/android-release.yml) publishes signed stable and alpha APKs to [GitHub Releases](https://github.com/andrepaim/parallax/releases). Android tags use `android-v1.0.0` for stable releases and a suffix such as `-alpha.1` for previews. A plain `v` tag triggers the separate Pronto Pages workflow.

1. Set a higher `parallaxVersionCode` and a new `parallaxVersionName` in [android/gradle.properties](gradle.properties). Write notes in `docs/releases/<version>.md`. Commit and push the changes to main.
2. Tag the main commit using the version in those properties. This command starts publication.

```sh
version=$(sed -n 's/^parallaxVersionName=//p' android/gradle.properties)
git tag -a "android-v$version" -m "Parallax $version"
git push origin "refs/tags/android-v$version"
```

3. Check the workflow run. It tests and lints the release variant, builds an unsigned APK, then verifies the manifest, aligns and signs the APK in a separate job. The release includes the signed APK, corresponding source archive and SHA256SUMS. Download all three files into a clean directory and run `sha256sum -c SHA256SUMS`. Rerunning a job can complete a draft. A published release is left unchanged.

The `alpha-release` GitHub environment allows `android-v*` tags. Its encrypted secrets are `ALPHA_KEYSTORE_BASE64` (PKCS12 with alias `parallax-alpha`) and `ALPHA_KEYSTORE_PASSWORD` (the same password for store and key). Retain a private backup outside the checkout. Future updates require the same signing identity. The SHA-256 fingerprint is pinned in [the signing script](../tools/sign-android-release.sh).

The release package is `dev.parallax.app`. Current debug builds install separately as `dev.parallax.app.debug`. The original local prototype used the release package with a different certificate. Preserve wanted links before removing that prototype, as Android deletes local data on uninstall.

</details>

## License and credits

Parallax is licensed under the [GNU General Public License v3.0 only](../LICENSE). Its ChatGPT account integration adapts work from [DistillPod](https://github.com/andrepaim/distillpod) and [Libretto](https://github.com/andrepaim/libretto). See the [source attribution](app/src/main/java/dev/parallax/app/account/ATTRIBUTION.md) and [bundled Inter and Newsreader font licenses](app/src/main/assets/licenses/).

PDF text extraction uses [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) under the Apache License 2.0.

Parallax is an independent project, not affiliated with or endorsed by OpenAI or any news publisher. ChatGPT is a trademark of OpenAI. The sample news story is fictional.
