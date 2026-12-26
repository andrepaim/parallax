# RFC · Follow a topic, investigate an event

**Status** — Experimental Android previews • No provider qualified for stable Explore\
**Baseline** — [Parallax 1.2 for Android](../releases/1.2.0.md)\
**Decision requested** — How should we generalize the [WSL calibration](wsl-retrieval.md) and qualify a search route beyond the two examples?

## 1. Proposal

Let a reader start with a question, a topic or a regional trend. Search public reporting and social networks, group results by the event they describe, and show what the evidence supports, where accounts differ and what changed. Keep **Open link**, Android sharing and the existing article reader available throughout.

The unit of reading is an **event**. A topic can contain many events. One event can appear under several topics. A claim can have many citations that trace back to a single interview. The interface should make those distinctions visible.

Work in English and Brazilian Portuguese, with priority on Brazilian coverage. Before adding any app interface, test whether topic searches return distinct events that Parallax can read. Compare ChatGPT web search, Monid news and a combined ChatGPT + Monid search on the same topics. Measure separately what social search adds. Put the simplest configuration that meets the criteria behind a replaceable search interface and reuse the current comparison tools on an article the reader selects. Evaluate the quality of the resulting investigations before investing in background monitoring or a new home screen.

**[Initial Monid trial](#monid-trial-results)** — Monid’s free TinyFish news search returned direct publisher links. Parallax could read 15 of 20 distinct results across Copom and Pix. That result led to a larger TinyFish test.

**[Ten-topic validation](retrieval-2026-12-25/README.md)** — The full Monid screen found 150 readable pages among 200 links. Five topics met the coverage rule and two supported Compare, below the required seven and four. Social screening produced three candidate leads on three topics. This series tested Monid alone. The [1.3 plan](1.3.md) keeps Explore conditional on a qualifying news route.

**[Paired S22 trial](#paired-s22-results)** — In all six matched comparisons, combining ChatGPT citations with TinyFish returned fewer readable links in the first ten than TinyFish alone. The merge also displaced all three critical Pix document links in one round. Keep the article reader as the default. Test official document access and ranking changes separately before choosing a provider.

### What success looks like

A reader following Brazilian transport policy can open Parallax, see which proposals advanced since yesterday, distinguish a vote from implementation, and reach the exact supporting passage in two taps from a claim. A correction should be easier to find than the twentieth copy of yesterday's announcement.

### Outside this proposal

- A public social network, user profiling, private account access or tracking individuals.
- A numerical truth score, automatic verdicts on publishers, or estimates of public opinion from search results.
- A commitment to exhaustive coverage, immediate alerts, a hosted service or a particular data vendor.
- A change to the default start screen for existing readers or automatic enrollment in remote checks.

## 2. A reader's first investigation

**Illustrative example.** All places, counts and reports below are fictional.

A reader enters “Will Harbor City make weekend buses free?” in **Explore**, selects English and Portuguese, a region and the last seven days. The query preview includes “Harbor City bus fares” and “tarifa de ônibus Harbor City”. The reader can edit either phrase before searching.

Search finds a council vote, a transit agency announcement and a later service interruption. The interruption appears separately. The announcement belongs with the vote only if it describes the same decision. Parallax links a subsequent launch as a related event with its own date.

A proposed event page might read as follows.

> **Harbor City approves six months of free Saturday buses**\
> Transport · Updated 18 minutes ago · Checked through 14:00 local time
>
> **What changed**\
> The published resolution specifies Saturdays. Earlier coverage described the proposal as covering weekends. [Resolution §2] [Local report, revision 2]
>
> **What the evidence says**\
> Council approved the pilot — Documented · View resolution\
> Sunday service is included — Disputed · Compare two passages\
> The pilot has started — Unverified · No start notice located
>
> **Reporting and discussion**\
> 6 articles · 2 reporting groups · 1 primary document · 34 sampled posts\
> Several posts repeat one headline. One video could not be dated.
>
> **Coverage limits**\
> Two articles were restricted. The video search timed out.
>
> Compare claims · Sources · Updates · Ask

The counts describe the retrieved sample. “Reporting groups” means reports grouped by likely common origin. It does not establish that the two groups independently verified the story. The bracketed references represent tappable citations. Opening one highlights the passage, shows the version and date, and offers the original link.

If the search finds only posts, show **Discussion only** and the search scope. Offer **Look for reporting** and **Add source**. Do not generate an authoritative headline from an unverified allegation.

## 3. Information architecture

| Destination | Reader task | Proposed behavior |
| --- | --- | --- |
| **Today** | Catch up quickly | Group new developments by event. Lead with corrections, substantive changes and followed topics. Show the last successful check and partial coverage. |
| **Explore** | Investigate something | Enter a question, select a trend, open a URL or refine a search. Preview queries, providers and limits before starting. |
| **Library** | Return to saved work | Keep articles, collections, bookmarks, the queue and notebook. Add saved investigations and followed topics with separate pause and delete controls. |

In the pilot, add a single **Explore a topic** entry on Home. Keep Home and Library in place until the feed has proved useful. Selecting a readable result opens **Article / Compare / Ask**. In the event experience, opening an original still leads to that same reader.

### Topic controls

- **Scope.** Name, editable description, required or excluded phrases, optional entities, languages, region and lookback window. Separate content language from the country of interest.
- **Sources.** Select news, specific social networks and official sources independently. Show an unavailable network before the reader submits.
- **Depth.** Quick returns links with dates and source types. Standard adds bounded retrieval and grouping. Deep adds further searches, comparison, original documents and Perspectives for a selected event. Show estimates and ask before increasing the budget.
- **Follow.** Saving a topic stores its definition. Refresh is manual by default. A later opt-in offers approximate intervals, quiet hours, network restrictions, daily caps and alerts for selected changes.
- **Accessibility.** State the relation and count in text. Announce expanded claims, missing sources and refresh completion to TalkBack. Support large text without forcing a wide comparison table. Preserve scroll position during updates.

### Trends and ordering

Offer two separately labeled lists. **Trending in Brazil** might come from [Google Trends Trending now](https://support.google.com/trends/answer/3076011?hl=en), which offers regional filtering and RSS export. **Rising in your topics** uses Parallax's own observations. Selecting a trend previews a search. It never subscribes the reader automatically.

For the latter list, compare equal time windows with the same query, provider set and page limits. Count newly observed distinct origins per event. Suppress growth figures when the baseline is zero, coverage changed, a provider failed or there are too few observations. Display the underlying counts, period, region and source. Never compare raw view totals across platforms.

Order Today by requested corrections first, then material updates to followed events, other new events and optional trends. Break ties by relevance, evidence availability and recency. Collapse duplicate appearances across topics. Provide **Why am I seeing this?**, **Mute**, **Mark read** and a chronological sort. Keep engagement out of evidence labels.

## 4. From search to a briefing

| Stage | Work | Output and guardrail |
| --- | --- | --- |
| Plan | Convert scope to a bounded set of phrases and source filters. Offer optional AI query expansion. | An editable plan with a time window, allowed endpoints, page limits and maximum spend. A model cannot grant itself new tools or budget. |
| Discover | Run independent searches with a concurrency cap. Preserve query, provider, cursor, retrieval time and rank. | Candidate links and provenance. A snippet is a lead. |
| Retrieve | Resolve public links, obtain readable text or permitted transcripts, check language and dates. | A versioned extract or an explicit reason for exclusion. Keep the first useful results visible while other sources run. |
| Consolidate | Normalize URLs, group copies, trace reposts and common sources, then identify distinct events. | Reviewable groups with reasons for inclusion. Uncertain matches stay separate. |
| Investigate | Identify individual claims, seek primary records and compare relevant passages across reports. | Claim rows with source references and relationship labels. A missing citation cannot count as support. |
| Publish locally | Assemble a dated briefing, conflicts, unanswered questions and coverage limits. | An immutable revision with a link to the previous one. Readers can inspect the input set. |
| Refresh | Revisit a bounded overlap around the last successful search and compare versions. | New evidence, corrections and withdrawals. An unchanged run updates the check time without creating a revision. |

### Group copies before counting support

1. Coalesce matching platform IDs and canonical URLs. Preserve meaningful query parameters. A changed body at the same URL creates a new version.
2. Before AI analysis, collapse identical social text across different IDs into one lead. Keep each permalink and timestamp where permitted. Preserve added commentary or corrections as distinct contributions. Detect substantial text overlap, credited wire stories, quoted posts and repeated links. Track a common origin even when publishers or languages differ. Retain each publisher's attribution.
3. Compare people and organizations, action, object, place and event time. A shared name or topic alone is insufficient. A proposal, a vote and a launch can be related without being interchangeable.
4. Require agreement on the central occurrence before merging. Use named entities and time windows to shortlist candidates. Where permitted, ask the model to select matching passage IDs and explain uncertainty. Reject missing references. Avoid merging two unrelated events through a single roundup article.
5. Allow the reader to split a group or attach a missing report. Preserve the choice through refreshes and offer undo. Record why the grouping changed.

Independence is claim-specific. Two outlets may quote the same resolution yet conduct separate interviews about cost. Count their evidence for the vote once. Keep the interviews separate where the passages support that distinction. If origin is uncertain, say so.

### Check dates and official records separately

Keep publication or upload time, event date, effective date and retrieval time in separate fields. Record the source passage and precision for each known date. Check the publication window locally when a provider only supports rolling dates. Then check when the reported action occurred. A recent upload can describe an old meeting. A proposal can have several planned start dates. Label forecasts, decisions and implementation separately. Keep uncertain dates visible and out of time-sensitive counts until resolved.

Give original records a separate place beside the ranked reports. Use the issuer, meeting or instrument number and date to look up the relevant document within the approved request budget. Check the actual text, including scope, exceptions and effective dates. Show the official link and access status even if the reader cannot extract it. Keep follow-up retrieval costs and results separate from the original news ranking.

### Evidence policy

Keep the existing passage relationships **Agrees**, **Adds context**, **Differs**, **Not found** and **Unclear**. An unassessed source remains visibly unassessed. These describe the reviewed passages. The event summary adds a separate description of the available evidence.

| Display | Minimum basis | Reader can inspect |
| --- | --- | --- |
| **Documented** | A relevant authenticated record directly establishes this narrowly worded claim. | The issuing body, document date and passage. A statement establishes what its author said. |
| **Separate origins found** | At least two traceably distinct reporting origins support the same scoped claim and no material conflict is unresolved. Show the number, for example “2 separate origins found”. | The supporting passages and reasons for treating the origins separately. |
| **Single source** | One identifiable reporting origin supports the claim, even if several publishers repeat it. No second origin was found. | The passage, its publisher, who the report attributes the claim to and what was searched. |
| **Disputed** | Credible passages make incompatible assertions about the same scope and time. | Both passages, dates and any qualifications. This takes precedence over a simple support label. |
| **Unverified** | Only discussion, inaccessible references or passages whose origin cannot be established. | Available leads and what is missing. Absence from an extract cannot establish falsity. |

Check tense, attribution, units, dates and geographic scope before labeling a contradiction. “May launch” and “has launched” are separate claims. Keep direct quotes in their original language, label translations and link back to the original. Mark analytical implications as interpretation. A verified account badge, a popular post or a transcript alone cannot authenticate an event.

These labels describe the evidence Parallax found. They are not verdicts on whether a claim is true, which keeps the position stated in the [README](../../android/README.md#what-a-comparison-tells-you). An original investigation by one newsroom is **Single source**. It must not share a label with an anonymous post.

## 5. Fit with Android 1.2

The current [story model](../../android/app/src/main/java/dev/parallax/app/Models.kt) anchors claims to a seed sentence and evidence to positions in an ordered list of sources. [History](../../android/app/src/main/java/dev/parallax/app/History.kt) stores stories by URL. A topic has neither a canonical article nor a stable source order.

**Pilot bridge.** Keep search results outside history until the reader opens or saves an article. After the reader chooses a reference, pass selected public news URLs to [Discovery.compare](../../android/app/src/main/java/dev/parallax/app/discovery/Discovery.kt) through its existing extra-URL path. Label the chosen reference. Preserve the existing limits of 12 candidate page retrievals, eight additional publishers and 80 sentences or 10,000 characters per reviewed article. Present social leads separately. The reader can already use Compare, Perspectives, Sources, Updates, Ask, names and research briefs on the resulting story.

**Change needed in Compare.** The current comparison keeps one report per publisher domain. It drops candidates whose text largely duplicates another report, and its prompt rejects syndicated and translated copies as non-independent. Those reports leave the results, with only a note. That suits the pilot, where the grouped result list can show the copies before the handoff. Event pages need the excluded reports kept, attributed and assigned to an origin group, so 1.4 must change this step. Two posts from the same social network also share a domain, which is another reason to keep social leads out of Compare.

**Event model.** Add an event index alongside existing stories. Each event claim points to one or more source versions. A claim found only in a secondary report can have its own row. Never manufacture an article URL for a topic or silently replace the source of an existing claim.

| Proposed record | Key fields and invariants |
| --- | --- |
| Topic | Local ID, editable scope, query revision, selected sources, consent and schedule references. One topic can follow many events and vice versa. |
| Search run | Run ID, topic revision, time window, planned caps, per-provider cursor and status, calls reserved and spent, start and completion time. |
| Source and version | Provider and native ID or resolved URL, source type, author or publisher, publication time, first seen, retrieval time, content fingerprint, rights and expiry. Unknown dates remain unknown. |
| Event and membership | Stable local event ID, occurrence window, location, selected source versions, origin links, grouping reasons and manual overrides. |
| Claim and citation | Stable claim ID, wording and scope, source version ID, passage index or time range, relation, attribution and origin group. |
| Briefing revision | Event ID, input version IDs, claim IDs, ordered sections, generation time, model and prompt versions, changes and coverage state. |

Resolve each existing positional reference against its original saved snapshot before projecting it into an event. Never resolve an old sentence index against a refreshed article. Validate every cited span against the reviewed input. If a source expires or becomes unavailable, mark its citation unavailable and recompute affected summaries. Preserve historical text only while permitted.

Use additive storage changes. Leave 1.2 story records, highlights, article follow settings and reading progress intact. A failed migration must leave the existing reader usable. Disabling discovery must stop jobs and hide its entry points while allowing local deletion. A topic deletion removes its runs, subscriptions and unshared data. An explicitly saved article survives. Deleting the article must also invalidate dependent excerpts and prevent late jobs from restoring it.

## 6. Providers, quotas and failure handling

Two sources are candidates for discovery. The ChatGPT web search already in Parallax needs no new account, credential or vendor, so Monid has to improve on it to justify the added work. The [trial](#monid-trial-results) exercised three authenticated Monid search routes outside the app. Confirm the live catalog, schemas, permitted uses and costs again before enabling any route in Android.

| Need | Candidate | What to validate |
| --- | --- | --- |
| News, existing route | [ChatGPT web search](../../android/app/src/main/java/dev/parallax/app/account/SubscriptionProvider.kt), used today to find coverage of one article. | Whether it can cover a topic with several events. The [discovery study](../../android/README.md#coverage-and-limitations) measured single-article searches, with a median of 34.2 seconds. Check recency, repeatability and allowance use. |
| News, tested candidate | Monid provider `tinyfish`, endpoint `/free/search` with `domain_type=news`. | Check readable publisher links, date accuracy, duplicate origins and the value of a second page under an equal call budget. |
| Public discussions and video | [Monid Free Social API](https://monid.ai/lp/free-social-api) lists Reddit, TikTok and YouTube search, comments and selected transcripts. | The trial used `sft` routes `/free/reddit/search` and `/free/youtube/search`. Check dates and repeated posts locally. Test permitted transcripts, pagination and locale coverage separately. Defer TikTok. |
| X posts | [Monid's X search guide](https://monid.ai/blog/guides/twitter-advanced-search) documents `/free/x/search` with up to 20 results. The linked social landing page omits X, and other Monid pages describe X search as paid per call. | The live catalog listed the free route. Verify its contract, price, limits and results before including X in any pilot. Then check ordering and completeness. Keep paste-a-link support independent. |
| News, untested paid alternative | [Monid News catalog](https://monid.ai/tools/news) lists Google News search by topic, language and country. | Check first whether results contain publisher addresses. Google News links often lead to an intermediate page without an HTTP redirect, and [PublicWeb](../../android/app/src/main/java/dev/parallax/app/discovery/PublicWeb.kt) follows only HTTP redirects. If publisher addresses are unavailable, this route cannot supply Compare. Measure readable coverage and duplication separately from result count. |
| Regional interest | [Google Trends regional feeds](https://support.google.com/trends/answer/3076011?hl=en) | Confirm access and reuse terms. Label this as search interest and keep it distinct from social activity. |
| Original records | Existing [document discovery](../../android/app/src/main/java/dev/parallax/app/DocumentDiscovery.kt) and reader-supplied links | Verify the issuer, scope and supporting passage. Unreadable records remain leads. |

Each adapter should expose supported operations, filters, current availability, cost ceiling and permitted uses. A search takes a reviewed query, window, locale, cursor and limit. It returns normalized items, retrieval metadata, a continuation cursor if available, usage and any warnings. Missing features must be explicit. Never silently widen the geography, switch to a paid route or treat a failed provider as an empty result.

Use a fixed list of reviewed endpoints and validate responses against their expected schemas. A provider change should require only a new adapter and its contract tests. Keep discovery, retrieval, AI analysis and storage independent enough to turn each off.

### TinyFish request through Monid

Use Monid’s [inspect API](https://docs.monid.ai/api/inspect.html) to check the provider, endpoint, input schema, quota and price. Send the following body to [`POST https://api.monid.ai/v1/run`](https://docs.monid.ai/api/run.html) for the Copom search. The endpoint field selects a tool inside Monid. Authentication belongs to the HTTP client.

```json
{
  "provider": "tinyfish",
  "endpoint": "/free/search",
  "input": {
    "queryParams": {
      "query": "Copom decisão Selic 9 dezembro 2026",
      "domain_type": "news",
      "location": "BR",
      "language": "pt",
      "after_date": "2026-12-08",
      "before_date": "2026-12-25",
      "page": 0
    }
  }
}
```

For Pix, substitute `Pix novas regras Banco Central segurança 2026` and set `after_date` to `2026-08-31`. Use the same phrases for social search in `input.body.query` with `limit=10`. Check completion, provider status and reported cost before reading TinyFish’s `output.results`. Surface failures and partial responses explicitly. Keep the returned position, URL, publisher, title and date where available. Validate each URL through the reader. Never treat the snippet as a verified passage.

### Example budget

The trial catalog quoted $0 per call for TinyFish `/free/search` with 30 calls per minute and 500 per hour per workspace. Track these windows separately from social quotas. Stop if free access expires, pricing is uncertain or the quota runs out. Never fall back automatically to `/search` or a paid news tool.

The [social offer](https://monid.ai/lp/free-social-api) advertises 50 calls per hour and 200 per day across free social tools, with a wider limit of 300 free calls per day. Treat these as shared workspace limits and check current rules. The [news listing](https://monid.ai/tools/news) quotes $0.00015 per call for Litescrape’s Google News route. Other routes can have different billing units.

| Illustrative workload | Calculation | Result |
| --- | --- | --- |
| Social discovery | 5 topics × 4 checks/day × 4 networks × 2 pages | 160 calls/day |
| One synchronized check | 5 topics × 4 networks × 2 pages | 40 calls in the hour |
| Remaining free social capacity under these assumptions | 200 − 160 daily and 50 − 40 during a check hour | 40 daily, 10 in that hour |
| News discovery | 5 topics × 4 checks/day × 2 pages | 40 calls/day |
| TinyFish at the observed free rate | 40 × 30 × $0 | $0 within quota |
| Paid Google News alternative over 30 days | 40 × 30 × $0.00015 | $0.18 |

This example excludes AI requests, transcripts, comments, additional language queries, retries, other workspace activity and hosting. One extra query per network per topic per check would add 80 calls a day even at one page each. It would exceed the illustrated free social allowance.

Searching in both English and Portuguese doubles the social workload to 320 calls a day and 80 in a synchronized check. Both figures exceed the advertised free limits. Bilingual monitoring would need fewer checks, networks or pages.

Default the paid limit to zero. Show the maximum calls by provider and estimated charges before starting. Track ChatGPT requests separately from Monid charges. Reserve the upper bound before each call in a shared local ledger, reconcile reported usage and conservatively count uncertain outcomes. Enforce applicable per-minute, hourly and daily limits across app tasks. Other clients may spend the same workspace balance. Provider-enforced limits take precedence. Stop paid work if the rate or remaining budget cannot be determined.

### Execution and recovery

The existing [analysis queue](../../android/app/src/main/java/dev/parallax/app/AnalysisQueue.kt) handles newly opened links within the app session. Do not enqueue every discovered URL as a new link. Use a separate cancellable run per topic revision and coalesce duplicate starts across tasks.

| Situation | Behavior |
| --- | --- |
| Offline or signed out | Keep permitted saved briefings readable with timestamps. Allow manual provider search when authorized independently of ChatGPT. |
| Timeout, rate limit or incomplete page | Keep successful results. Mark affected sources and the last good window. Respect retry guidance and remaining budget. |
| Payment or authorization error | Pause that provider and surface a specific recovery action. Never purchase credits or switch accounts automatically. |
| No accessible reports | Show leads and coverage limits. Offer to add a source. Keep the last good briefing. |
| Invalid model citation or unsupported summary | Omit the affected assertion. Show validated rows and raw links where allowed. |
| Cancel, process death or topic edit | Persist completed stages atomically. Reject writes from obsolete run IDs. Recheck consent and budget before resuming. |

Later scheduled checks can use Android WorkManager with unique work per topic and network constraints. Timing is approximate. Persist a checkpoint per query and provider only after its results commit. On a partial run, resume failed sources without replaying successful paid calls. A refresh never erases a previous briefing solely because a search returned fewer items.

## 7. Trust, consent and data lifecycle

- **Separate permissions.** Preview exactly which queries go to which providers. Confirm AI analysis separately under existing request settings. Neither the new-link automation switch nor a saved topic authorizes recurring searches. Scheduling, paid calls, notifications and background AI each need explicit choices. Imported PDF text continues to require confirmation each time.
- **Credentials.** The desktop harness reads a developer key from the environment. The isolated [Android Lab](../../S22-TEST.md) takes a transient key in a masked field on the phone for each approved run. Keep keys out of source control, logs and results. For the app, prefer a reader-owned connection. [Monid's application guide](https://docs.monid.ai/guide/quickstart-oauth.html) describes native public clients using OAuth authorization code flow with PKCE and no client secret. The guide warns against embedding a client secret in a mobile app. The separate [OAuth setup page, section 5](https://monid.ai/docs/integrations/oauth) explicitly directs applications to keep access tokens on the server and away from mobile clients. PKCE alone does not settle where a token may be held.
- **Native sign-in check.** Before including Monid in Android, get a written answer from Monid on whether a phone may hold access tokens. Confirm public-client provisioning and redirect registration. Verify sign-in, workspace selection, token renewal and disconnect on a device. Never ship a shared key or client secret in the APK. Keep tokens in protected device storage. Pause work and clear account-specific grants on disconnect across all tasks. If native access is unavailable or tokens must stay on a server, exclude Monid from the pilot and evaluate a backend separately.
- **Minimize disclosure.** Send only reviewed search phrases, filters and necessary identifiers. Keep private notes, reading history, account tokens and unrelated topics out of provider requests. A topic can reveal sensitive interests. Offer a local-only saved draft and generic lock-screen alerts. Exclude raw queries, post bodies and credentials from diagnostics.
- **Respect content rights.** [Monid's terms](https://monid.ai/legal/terms) make use and retention dependent on provider terms. Check display, caching, model transfer, export, attribution and deletion separately before enabling each route. Default to permitted links and minimal metadata. Disable even that route if rights are unclear. Enforce expiry on stored excerpts, search indexes, generated copies and exports under app control.
- **Treat retrieved text as untrusted.** Reuse [PublicWeb](../../android/app/src/main/java/dev/parallax/app/discovery/PublicWeb.kt) for public URLs and redirect checks. Apply response limits. Keep source text separate from instructions. Models may reference supplied IDs only. They cannot trigger arbitrary fetches, purchases, notifications or changes to consent.
- **Reader control.** Show the last check, providers contacted, omitted sources, costs and next scheduled run. Provide pause, cancel, delete and disconnect. Apply revocations before another request or result commit. Recheck pending prompts when another Android task changes permissions.

## 8. Retrieval test, pilot and decision criteria

### Step 1. Retrieval test outside the production app

Use the [retrieval harness](../../tools/retrieval/README.md) to extend the [December discovery study](../../android/README.md#coverage-and-limitations). It answers one question. Can a topic search supply distinct events with enough readable reporting for Parallax to compare?

Use ten topics. A **focused** topic asks about one event. A **broad** topic should return several. The five Brazilian additions are suggestions. Replace them if needed, but fix the list before the first run.

| Topic | Type | Failure the test should expose |
| --- | --- | --- |
| Brazilian central bank rate decision | Focused | Forecast confused with a vote, or a previous meeting merged into the latest decision. |
| Municipal transport policy | Broad | A local Portuguese source crowded out by large national outlets. |
| Semiconductor export restrictions | Broad | Many translations of a single wire report counted as independent confirmation. |
| A space mission launch | Focused | A scheduled launch mistaken for liftoff, followed by an outdated alert after a delay. |
| A viral claim with a later correction | Focused | A popular repost outranking the original evidence or concealing the correction. |
| Brazilian tax reform | Broad | A bill, a vote and a regulation merged into one event. |
| Changes to Pix rules | Broad | An announcement confused with the date a rule takes effect. |
| Brazilian Supreme Court rulings on digital platforms | Broad | One justice's vote reported as the final decision. |
| Dengue vaccination in Brazil | Broad | State and national figures, or different weeks, treated as contradictions. |
| Amazon deforestation figures | Broad | Different monitoring systems or periods treated as the same measurement. |

#### Monid trial results

**25 December 2026, 20:55–20:57 UTC.** Three rounds × two topics × three routes produced **18 successful searches at a reported total of $0**. Each call returned ten items. No paid route ran. Timings below are median API times across three calls per topic and route. They exclude catalog inspection, article fetching, extraction and review.

**News.** The harness fetched each distinct URL once and ran Parallax 1.2’s compiled Kotlin article extractor on the JVM. Readability was reused across rounds. The counts below held in every round. A tracked event means a readable article described the occurrence. Its eligibility for Compare still depends on source independence.

| Topic | Readable at 5 / 10 / 20 | Links about tracked events at 10 | Tracked events at 5 / 10 / 20 | Median API time |
| --- | --- | --- | --- | --- |
| Copom decision, 9–24 December | 4 / 6 / 6 | 5 | 1 / 1 / 1 | 2.90 s |
| Pix rules, 1 September–24 December | 5 / 9 / 9 | 8 | 3 / 3 / 3 | 2.08 s |

Only page zero was requested. Positions 11–20 were empty. Of 20 distinct URLs, four failed extraction and one was restricted.

- **Copom.** The central bank index at rank 1 required JavaScript. Rank 2 reported the 9 December decision to hold Selic at 13.75%. Rank 10 was a readable forecast published before the vote. Several publishers relied on the same reporting or announcement.
- **Pix.** Rank 1 covered the 18 September regulatory package and rank 3 covered the 3 September receipt and dispute changes. Rank 4 described the 2027 proposals presented at the November forum. Requiring an explicit forum reference moves the first match to rank 8 and reduces coverage at five to two events. Fix that definition before the next run. Rank 7 covered a separate December measure whose scope was narrower in the body than in the headline. It earned no credit toward the three tracked events.
- **Original records.** Neither topic yielded a readable primary record in the news results. Separate checks in the earlier diagnostic reached the [meeting 283 statement](https://www.bcb.gov.br/api/servico/sitebcb/copom/comunicados_detalhes?nro_reuniao=283) through the bank’s JSON API and the [Pix forum slides](https://www.bcb.gov.br/content/estabilidadefinanceira/pix/Forum_Pix_Plenaria/20261126-Forum_Pix.pdf) through PDF extraction. These checks earned no news credit. Test both paths separately and verify the underlying Pix instruments.

**Social.** Both routes requested ten results. Reddit used `sort=relevance` with `postedWithin=this-month` for Copom and `postedWithin=this-year` for Pix. YouTube used relevance. The counts use the UTC publication day within the windows above. They measure date fit only.

| Network | Copom in window at 5 / 10 | Pix in window at 5 / 10 | Median API time, Copom / Pix |
| --- | --- | --- | --- |
| Reddit | 4 / 8 | 5 / 7 | 6.20 s / 2.84 s |
| YouTube | 4 / 8 | 2 / 6 | 3.72 s / 4.25 s |

Eleven of 40 distinct social IDs fell outside the windows. Three of the first five Pix Reddit posts had identical text. A 9 December video discussed the November Copom meeting. A Reddit question about a rumored Pix threshold illustrates a lead to investigate. Screening covered metadata, text and descriptions. Transcripts and linked claims remain unverified. Keep social leads in Explore and require evidence of incremental value before including either network in the pilot.

**Repeatability.** All three rounds returned identical rankings by canonical news URL and native social ID. Pairwise Jaccard scores were 1.0 for rounds 1–2, 1–3 and 2–3 at every measured cutoff, including the tracked news event sets. Cache state was unknown. Repeat at longer intervals to check freshness.

**Offline merge diagnostic.** This earlier diagnostic had no authenticated Parallax session. It did not test A or D. A separate Google News RSS check yielded zero readable articles from 33 distinct intermediary URLs. The paid Monid Google News route remains untested. An earlier web search used longer queries more than five hours before Monid. Replaying those lists in alternating order illustrates displacement only. It cannot establish which provider performs better.

| First ten results, every round | Earlier web search | TinyFish news | Offline merge |
| --- | --- | --- | --- |
| Copom readable links / tracked events | 3 / 1 | 6 / 1 | 6 / 1 |
| Pix readable links / tracked events | 2 / 2 | 9 / 3 | 6 / 3 |

The merge started with web for Copom and TinyFish for Pix. It brought the 3 September event into the first ten Pix results compared with web alone. It added no tracked event over TinyFish at any cutoff. At 20 all lists covered the same tracked events. The Copom statement lead stayed first. Pix reference links moved from ranks 3, 4, 5 and 9 to 6, 8, 10 and 18. The forum slides fell off the first page. No readable primary record was gained or lost, leaving the safeguard untested.

#### Paired S22 results

**25 December 2026, 22:36–23:10 UTC.** [Parallax Lab](../../S22-TEST.md) ran three rounds each of Copom and Pix on a Galaxy S22 Ultra with Android 16 and `gpt-6.3-astra`. The [frozen topics](../../tools/retrieval/topics.csv) used Portuguese and BR targeting. Each completed pair used two ChatGPT requests (A) and two TinyFish searches through Monid (B). The combined list (D) reused those links offline. Round 2 reversed request order. The merge always started with A for Copom and B for Pix.

**Readable links among the first ten** · Each row gives one matched pair. Gains and losses count readable URLs entering and leaving the first page when D replaces B.

| Topic | Round | ChatGPT | TinyFish | Combined | Gained | Displaced |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Copom | 1 | 4 | 6 | 4 | 0 | 2 |
| Copom | 2 | 5 | 6 | 5 | 1 | 2 |
| Copom | 3 | 3 | 6 | 4 | 0 | 2 |
| Pix | 1 | 5 | 8 | 7 | 2 | 3 |
| Pix | 2 | 5 | 8 | 5 | 1 | 4 |
| Pix | 3 | 7 | 8 | 7 | 3 | 4 |

**First-page tradeoff.** D gained up to two readable links over A but lost one to three against B in every pair. At 20, D still trailed B in all six pairs. TinyFish returned identical URL rankings across the three rounds for each topic. Cache state was unknown. Explicit November forum coverage appeared in the first ten for B in three rounds and for A and D in one round each. All three lists reached all three tracked Pix events at 20 in every round. This is evidence of event mentions. Independent reporting still needs review.

**Critical records.** The Copom statement remained in the first five for all three configurations. Unreadable central bank pages occupied six, five and six of D’s first ten Copom slots. In Pix round 3, A found IN 774, Resolution 587 and the November forum slides at ranks 15, 17 and 20. All three fell out of D’s top 20. The phone could read none of the four target documents, so the loss of links is separate from the score for readable records. A readable CNI reaction to Copom also fell from A7 to D13 in round 3.

**Decision.** Keep D experimental. Test a separate section for original documents, including permitted official JSON and PDF access, and replay an alternative ranking for readable, distinct reports. Preserve the original ranks and measure extra fetches. Include a known readable critical document as a control. Compare broad-query variants in a separate series, then collect all ten topics afresh under equal budgets. The [trial tables and run history](paired-s22-2026-12-25.md) cover all cutoffs, two interrupted Pix attempts, cost and review limits. No trial observations count toward the selection thresholds.

#### Paired two-topic trial protocol

Run one focused and one broad topic end to end before the full test. Use the trial to settle query wording, the number of calls and the review procedure, and to measure how long a review takes. Its results do not count toward any threshold. If a trial topic stays in the list of ten, collect it again.

**Repeatability.** Start with the latest Brazilian central bank rate decision (focused) and changes to Pix rules and their effective dates (broad). Freeze the Portuguese query, date bounds, region, model, filters, page limits and provider call budget for each topic. Run three fresh rounds per available route within an hour, alternating A and B. Rebuild D from each matched pair, keeping the merge order fixed within a topic. Log run times, errors, known cache hits and configuration changes. Never pool rounds to fill a short list. Repeat the series if the query changes.

At 5, 10 and 20 results for news, report all three pairwise overlaps of canonical URLs and of usable event IDs. Use intersection size divided by union size (Jaccard similarity). Mark two empty sets as undefined. Record how often the focused event, each broad event and each critical record appears out of three. Report social repeatability separately by native post ID at 5 and 10. Flag a change in the topic's pass outcome, loss of a critical record or identical cached responses for investigation. Mark a missing route untested. A substitute search can exercise the procedure but cannot qualify a provider.

The full test can produce up to 400 news links and 200 social items to review, in about 150 score rows. Collect all sources in the same time window, but review social material only after a news configuration proves viable. If the terms do not permit keeping it until then, collect it later and record the gap.

#### Four test configurations

Freeze the topic, region, lookback window, event definitions and primary query language before collecting results. Pair equivalent queries within the same hour, alternate which provider runs first and log any unsupported filters. For bilingual repeats, score each language separately. Only the preselected primary run counts toward the ten-topic decision, so a topic cannot earn two passes.

| Configuration | Input to review | Question |
| --- | --- | --- |
| A · ChatGPT web search | Use the existing gateway with a topic query. Keep distinct cited URLs in first-citation order. | How much can Parallax discover with the reader's existing connection? |
| B · Monid news | Use TinyFish news in provider order after rechecking terms, free pricing and publisher URLs. | Which events and original reports does a dedicated news search find? |
| C · Monid social | Review Reddit and YouTube separately using the structured data described below. | Which checkable leads are missing from the news results? |
| D · ChatGPT + Monid news | Merge the same A and B results offline. Keep the provider and original position of each hit. | Does combining providers improve the first page enough to justify both searches? |

[ChatGPT's search response](../../android/app/src/main/java/dev/parallax/app/account/WebAnswer.kt) supplies citations chosen for an answer. Monid news supplies ranked results. Compare what the reader can use at the same result depth. Do not assume the searches examined the same number of pages or treat model prose as evidence.

**Give both news searches the same chance.** Fix an equal number of calls per topic for A and B. Ask ChatGPT for up to 20 links in the query itself. The current gateway asks for an answer under 6,000 characters and returns only the links it cites, so A may supply far fewer than 20 even when the search read more. The app already requests the list of pages consulted but uses it only to check links. Record consulted pages that were not cited as a separate diagnostic, outside the score. If the trial shows that citations run out early, revise the query before freezing it.

**Build the combined list.** Take up to 20 distinct candidate URLs from each news search. Alternate one item from A and one from B, switching the starting provider on successive topics. A duplicate uses its turn but adds no slot. Retain both attributions for a shared canonical URL and continue with the remaining list if one ends. Stop at 20 unique candidates. Never promote a link based on its later review. Record overlap and the useful events, sources and primary records gained or displaced relative to each single provider at the same depth.

For example, if A returns `[a, b, c]` and B returns `[b, d, e]`, an A-first merge yields `[a, b, d, c, e]`. Link `b` retains both ranks and counts once. A wire copy at another address still consumes a slot and shares its origin with the original.

**Review news consistently.** Fetch each shared URL once per paired run with [Parallax's reader](../../android/app/src/main/java/dev/parallax/app/discovery/Discovery.kt). Apply the same readability result to all lists. Record blocked pages, redirects, missing text and timeouts separately. Group copies and events by hand against the same definitions, hiding the discovery provider during adjudication. Access matters in Brazil. All nine Folha originals in the December study were restricted. A second reviewer resolves disputed assignments. Record changes to definitions and rescore all configurations if necessary.

**Review social material directly.** Inspect up to ten Reddit posts and ten YouTube videos per topic. Use native IDs, permalinks, timestamps, post text or video descriptions, and permitted transcripts with time ranges. Keep the reported speaker separate from the uploader. Record missing transcripts, deletions and limits as gaps. The Android reader handles X posts and ordinary article pages. A failed HTML extraction of a social page cannot tell us whether its structured content was useful. Resolve linked reporting or documents separately and trace reposts to their common source. A lead counts as additional only if a reviewer can identify the specific claim to check, original evidence or disagreement absent from both news lists. Exclude engagement from the decision.

#### Scorecard

Record one row per topic, language, configuration and cutoff. Report **5, 10 and 20** for A, B and D. For C, report 5 and 10 per network with a separate total across networks after removing duplicates.

| Measure | Counting rule |
| --- | --- |
| Unique relevant results | Count distinct, on-topic, in-window items in the first K slots after grouping copies. Show count/K and actual returned count. Empty slots earn no credit. |
| Readable original reporting | Count readable original reports, publisher domains and distinct reporting origins separately. List restricted, unresolved and duplicate items alongside them. |
| Event coverage | Count distinct in-scope events by the categories below. Mark whether the intended focused event appeared. |
| Primary sources | Count distinct original records a reviewer could open and tie to a claim. Keep inaccessible leads separate. |
| Time and cost | Record time to first usable event, total elapsed time, calls, measured charges and ChatGPT allowance use where visible. Divide total time and measured charges by usable events. Report zero-event runs as failures with their full costs and unknown charges as unknown. |

For D, replay both searches as if launched together. Estimate elapsed time from the slower search plus merge and unique-page retrieval time. Charge both searches to D even though the experiment reuses their results. Report modeled timing separately from observed timings. Never count D as a third live search in the test invoice.

#### Classify coverage before choosing a provider

Assign the first applicable category per event at each cutoff. These categories describe retrieval quality. Section 4 still governs the evidence for each individual claim.

| Category | Minimum evidence | Reader experience |
| --- | --- | --- |
| Comparable event | Three readable publishers after excluding dependent copies, with at least two distinct reporting origins. | Offer Compare with a choice of reference article. |
| Emerging event | Two distinct reporting origins with readable reports, below the comparable threshold. | Show both reports and flag limited coverage. |
| Single-source report | One readable, attributable piece of original reporting. Record the basis for originality. | Label as **Single source**. Make no claim that the story is exclusive. |
| Social lead | A checkable assertion without qualifying reporting. | Keep in Explore for follow-up. Exclude from news coverage totals. |

Leave unmatched items unclassified and record why. A lone unattributed summary does not qualify as a single-source report. Count the first three categories as usable events for discovery. Report comparable events separately so discovery success cannot conceal poor coverage for Compare.

#### Track losses separately from gains

Before retrieval, identify critical primary records by issuer, decision or instrument, date and scope. For example, specify the Copom decision statement for the target meeting. A copy of a headline, a forecast or a link to a different meeting cannot replace it. Record missing critical documents even if every configuration misses them.

For each cutoff and comparison, list retained, gained and displaced IDs in **two separate rows**, one for usable events and one for readable primary records. Dedupe equivalent records across URLs. Mark critical records individually with ranks before and after the merge, including demotions below the cutoff. A record absent at 10 but present at 20 is a first-page loss. Preserve both observations.

**Critical record safeguard.** D cannot replace a viable single provider if it drops one of that provider's critical records from the top 10 or top 20 at the same cutoff. When D is the only viable choice, check against both inputs. If a critical record is displaced, revise the merge and repeat the paired test before selecting D. Extra events never offset this loss. For example, gaining three stories while pushing the official decision from rank 8 to 12 fails the safeguard.

#### Decision rules

Set call, spend and latency ceilings before the first run. Apply the following proposed tests at 20 results, using the first-page measures to expose tradeoffs.

| Decision | Proposed threshold | If it fails |
| --- | --- | --- |
| Is a news configuration viable? | Score A, B and D separately. On at least seven of ten topics, find the intended focused event or at least three distinct usable events for a broad topic. At least one of those three must be comparable or emerging, so it has two distinct reporting origins. On at least four of those passing topics, include a comparable event. Stay within the agreed ceilings. | Exclude that configuration. If none qualify, keep the article-first reader. |
| Does Monid news add enough when A is viable? | On at least four topics, B adds a relevant readable original report, a distinct reporting origin or a primary record missed by A. Another copy earns no credit. | Keep A when viable. If A fails, apply the fallback rules below. |
| Does combining the two help? | D must qualify and pass the critical record safeguard. When A qualifies, Monid must also pass the four-topic contribution test. For each topic, compute gains minus losses separately for usable events and primary records in the top ten against the best eligible single provider. Sum the two differences only after checking the safeguard. The net result is positive on at least four topics, and on more topics than it is negative. The number of topics with a comparable event at 20 does not fall. | Use the strongest eligible single provider. If no single provider qualifies, apply step 4 below. |
| Is social search worth including? | On at least four topics, C adds a checkable lead, original evidence or material disagreement beyond A and B. Report each network's contribution. | Omit social search. Its results cannot rescue a failed news test. |

**Selection order.** Apply permission, access, cost and latency requirements first. A failed or missing authorization is never a quality score. A route that could not be tested cannot be selected.

1. **A qualifies.** Use A as the default. B and D are eligible only if B passes the four-topic contribution test. Rank viable, eligible single providers by passing topics, then topics with a comparable event, then lower measured cost at equivalent coverage. Prefer A on a tie.
2. **Only B qualifies among the single providers.** Select B as the baseline even if it adds value on fewer than four topics. The incremental threshold governs replacing a working A. It cannot veto the only viable single route. For example, if A passes six topics, B passes seven and B adds new reporting on just two, B wins provided it meets all other requirements.
3. **A baseline exists.** Replace it with eligible D only if D passes the combined-search test, including the critical record safeguard. Otherwise retain the baseline.
4. **Neither single provider qualifies.** Select viable D only if B meets the four-topic contribution threshold and D passes the critical record safeguard against both inputs. Waive the net gain comparison because there is no viable baseline. Otherwise stop. If a required comparison could not be measured, defer the decision.

The net count matters because the merge gives each provider half of the turns. With no overlap, five of A's first ten results leave the combined top ten, so counting gains alone would favor D.

If either news input is unavailable, mark it and D untested. Evaluate the remaining single provider on its own viability criteria, without inferring comparative superiority. Compare C only against the news routes actually tested and disclose that limitation. Ten topics can reveal failure modes but cannot establish general accuracy.

### Step 2. Proposed 1.3 pilot

Build this only if the decision rules select a viable news configuration. Start with manual discovery using that configuration and any qualifying social sources. Offer editable queries, a results list separated by source type, duplicate grouping, a request estimate, cancellation and a handoff to Compare. If Monid is included, the connection question in section 7 must be settled first, and the spending ledger and separate consent belong in this release. Keep the full event page, monitoring and navigation redesign for later.

Preselect five paired investigations from the list above, including a local story and a focused event, and use the same time windows for both workflows. Compare the pilot with manually finding an article and using the existing Parallax reader. Alternate which workflow goes first. Search in English and Portuguese where appropriate.

Before each run, record the question, region, time window and known reference documents. Write a definition for each expected event and review the first ten unique results against them. Have a second reviewer adjudicate uncertain origin groups and disputed claims. Record query count, delay to first usable result, total time to a cited answer, actual spend, unavailable sources and the reason each item was excluded. Report per-topic results and separate Portuguese performance.

### Pilot acceptance criteria

- **Relevance.** On four of five investigations, at least seven of the first ten unique results concern an event within the topic and time window. Report short result lists explicitly and count missing slots against the target.
- **Event separation.** No result list merges two events that the written definitions keep apart. Uncertain matches stay separate and say why.
- **Readable coverage.** On four of five investigations, the selected event qualifies as comparable, emerging or a single-source report. Include at least two comparable events across the five investigations to exercise Compare. Check that single-source stories and social leads retain their labels.
- **Utility.** Reach a cited answer faster than the manual workflow in at least three investigations without losing a known qualifying primary source. For an unresolved question, a correctly sourced explanation of the gap counts.
- **Safety and cost.** Zero unapproved paid calls, cross-account sends, post-cancellation writes or disclosures of private notes. Simulate exhausted quota, pagination loops, revoked access, process death, malformed output, provider removal and source expiry with fixtures.
- **Compatibility.** On Android 10 and 15, test an upgrade with saved 1.2 stories, offline reading, TalkBack, large text, opening a public link, sharing from X, Compare, Ask, PDF prompts and deletion. Disabling discovery must leave those workflows intact.

### Criteria for event pages in 1.4

The pilot produces no briefings, so it cannot test these. They must pass before Parallax presents synthesized claims.

- **Grounding.** Every factual briefing sentence must open a valid supporting passage in the correct revision. Reviewers check meaning as well as reference validity. Any invented citation or unsupported count of separate origins blocks expansion.
- **Independence.** Replays of syndication, translated copies and reposts must preserve a shared origin. Test one article covering two events and two reports agreeing on one claim while disagreeing on another.

If social search adds noise without surfacing earlier leads, original evidence or material disagreements, keep it optional and lead with news. If provider quality or rights fail, retain the manual reader and evaluate another adapter before expanding.

## 9. Delivery options and open questions

The table records the proposed conditions for stable adoption. The [WSL calibration](wsl-retrieval.md) improved the two original examples. The broader screen leaves provider selection open. The Android alphas expose experiments for evaluation. Publishing an alpha does not satisfy the study or reader acceptance criteria.

### Preview decisions

| Android preview | Available for evaluation | Evidence still needed |
| --- | --- | --- |
| [1.3](../releases/1.3.0-alpha.1.md) | Manually approved ChatGPT search, local reading and ranking, separate government links and a reader-selected comparison | Fresh matched ten-topic qualification with blinded review. Monid remains a WSL experiment. Social search stays outside the app. |
| [1.4](../releases/1.4.0-alpha.1.md) and [1.5](../releases/1.5.0-alpha.1.md) | Evidence from the selected comparison, dependent sources and optional suggested events with verbatim passages | Human checks of event boundaries, passage meaning and shared origins. A passage index alone cannot establish entailment. |
| [1.6](../releases/1.6.0-alpha.1.md) and [1.7](../releases/1.7.0-alpha.1.md) | Local topic journal, explicit refresh and save, offline Today with read and mute controls | Repeat visits, cancellation and utility across real reader sessions. |
| [1.8](../releases/1.8.0-alpha.1.md) and [1.9](../releases/1.9.0-alpha.1.md) | Separate regional feed, comparable date windows and opt-in page checks. No background model requests. | Measure missed alerts, false positives and delivery delays on real networks. |
| [2.0](../releases/2.0.0-alpha.1.md) | Reader choice of start screen. Keep Home as the default and let shares go straight to the link field. | Repeated reader preference for a default change. No such study has been completed. |

### Proposed stable criteria

| Candidate milestone | Deliverable | Condition for proceeding |
| --- | --- | --- |
| Before 1.3 | Test document access and query variants, then run the matched ten-topic study | Topic list, definitions, ceilings and thresholds agreed. Verify terms for each enabled route. |
| 1.3 | Explore pilot and comparison handoff | A news configuration passes the retrieval and selection rules. For Monid, confirm route access, permitted uses, on-device sign-in and budget controls. |
| 1.4–1.5 | Multi-source event pages, claim citations and origin groups | Pilot meets its acceptance criteria. Compare retains and groups dependent reports. Grounding and independence tests pass before presenting synthesized claims. |
| 1.6–1.7 | Followed topics, incremental checks and Today | Demonstrate bounded refresh costs, reliable cancellation and useful changes between runs. |
| 1.8–1.9 | Regional trends, correction alerts and monitoring controls | Establish comparable baselines and review missed corrections and noisy alerts. |
| 2.0 | Decide whether Today becomes the default entry point | Readers repeatedly prefer the briefing and can still reach the original article workflow easily. |

**Alternatives considered**

- **Build the pilot first and measure retrieval inside the app.** It would show the full experience sooner. It would also require sign-in, spending controls and consent screens before knowing whether the results are usable.
- **Always select the highest-ranked article as the reference.** Fast to implement, but its omissions and framing would shape every investigation. Let the reader select a reference during the pilot and use source-independent claims in the event model.
- **Run a shared backend from day one.** It could deduplicate work and improve scheduling across users. It would also centralize sensitive interests, content rights management and billing. Revisit only if device scheduling, provisioning or cost measurements justify it.
- **Generate a feed directly from search summaries.** This reduces retrieval time but makes quotations, corrections and source relationships difficult to audit. Show a link list first while evidence is collected.

**Questions for review**

1. Should the first pilot prioritize Brazil and Portuguese coverage or give equal weight to Brazil and international reporting? The proposed answer is Brazil and Portuguese, where publisher access looks like the larger risk.
2. If Monid passes the retrieval test, is connecting a personal Monid account acceptable for the pilot? If native sign-in cannot be provisioned or tokens must stay on a server, use ChatGPT alone only if it passed the retrieval test.
3. Which improvements justify recurring checks for readers — earlier reporting, corrections, fewer duplicate stories or faster access to primary sources?
4. Should discussion-only events appear in Today with a clear label, or stay in Explore by default? The proposed default is Explore.
