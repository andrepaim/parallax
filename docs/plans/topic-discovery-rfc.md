# RFC · Follow a topic, investigate an event

**Status** — Draft for discussion\
**Baseline** — [Parallax 1.2 for Android](../releases/1.2.0.md)\
**Decision requested** — Should Parallax test topic discovery with a small, on-demand pilot before committing to a personalized news feed?

## 1. Proposal

Let a reader start with a question, a topic or a regional trend. Search public reporting and social networks, group results by the event they describe, and show what the evidence supports, where accounts differ and what changed. Keep **Open link**, Android sharing and the existing article reader available throughout.

The unit of reading is an **event**. A topic can contain many events. One event can appear under several topics. A claim can have many citations that trace back to a single interview. The interface should make those distinctions visible.

Start with an English and Brazilian Portuguese pilot. Use Monid behind a replaceable search interface and reuse the current comparison tools on an article the reader selects. Evaluate the quality of the resulting investigations before investing in background monitoring or a new home screen.

### What success looks like

A reader following Brazilian transport policy can open Parallax, see which proposals advanced since yesterday, distinguish a vote from implementation, and reach the exact supporting passage in two taps from a claim. A correction should be easier to find than the twentieth copy of yesterday's announcement.

### Outside this proposal

- A public social network, user profiling, private account access or tracking individuals.
- A numerical truth score, automatic verdicts on publishers, or estimates of public opinion from search results.
- A commitment to exhaustive coverage, immediate alerts, a hosted service or a particular data vendor.
- Changes to the current app, its default permissions or the published release. This document proposes future work.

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
2. Detect substantial text overlap, credited wire stories, quoted posts and repeated links. Track a common origin even when publishers or languages differ. Retain each publisher's attribution.
3. Compare people and organizations, action, object, place and event time. A shared name or topic alone is insufficient. A proposal, a vote and a launch can be related without being interchangeable.
4. Require agreement on the central occurrence before merging. Use named entities and time windows to shortlist candidates. Where permitted, ask the model to select matching passage IDs and explain uncertainty. Reject missing references. Avoid merging two unrelated events through a single roundup article.
5. Allow the reader to split a group or attach a missing report. Preserve the choice through refreshes and offer undo. Record why the grouping changed.

Independence is claim-specific. Two outlets may quote the same resolution yet conduct separate interviews about cost. Count their evidence for the vote once. Keep the interviews separate where the passages support that distinction. If origin is uncertain, say so.

### Evidence policy

Keep the existing passage relationships **Agrees**, **Adds context**, **Differs**, **Not found** and **Unclear**. An unassessed source remains visibly unassessed. These describe the reviewed passages. The event summary adds a separate description of the available evidence.

| Display | Minimum basis | Reader can inspect |
| --- | --- | --- |
| **Documented** | A relevant authenticated record directly establishes this narrowly worded claim. | The issuing body, document date and passage. A statement establishes what its author said. |
| **Corroborated** | At least two traceably distinct reporting origins support the same scoped claim and no material conflict is unresolved. | The supporting passages and reasons for treating the origins separately. |
| **Disputed** | Credible passages make incompatible assertions about the same scope and time. | Both passages, dates and any qualifications. This takes precedence over a simple support label. |
| **Unverified** | Only discussion, inaccessible references, one unsupported report or uncertain origin. | Available leads and what is missing. Absence from an extract cannot establish falsity. |

Check tense, attribution, units, dates and geographic scope before labeling a contradiction. “May launch” and “has launched” are separate claims. Keep direct quotes in their original language, label translations and link back to the original. Mark analytical implications as interpretation. A verified account badge, a popular post or a transcript alone cannot authenticate an event.

## 5. Fit with Android 1.2

The current [story model](../../android/app/src/main/java/dev/parallax/app/Models.kt) anchors claims to a seed sentence and evidence to positions in an ordered list of sources. [History](../../android/app/src/main/java/dev/parallax/app/History.kt) stores stories by URL. A topic has neither a canonical article nor a stable source order.

**Pilot bridge.** Keep search results outside history until the reader opens or saves an article. After the reader chooses a reference, pass selected public news URLs to [Discovery.compare](../../android/app/src/main/java/dev/parallax/app/discovery/Discovery.kt) through its existing extra-URL path. Label the chosen reference. Preserve the existing limits of 12 candidate page retrievals, eight additional publishers and 80 sentences or 10,000 characters per reviewed article. Present social leads separately. The reader can already use Compare, Perspectives, Sources, Updates, Ask, names and research briefs on the resulting story.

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

Monid is the first candidate for discovery. The following is a documentation review. No authenticated calls, commercial agreement or measured coverage are assumed. Confirm the live catalog, schemas, terms and costs before enabling a route.

| Need | Candidate | What to validate |
| --- | --- | --- |
| Public discussions and video | [Monid Free Social API](https://monid.ai/lp/free-social-api) lists Reddit, TikTok and YouTube search, comments and selected transcripts. | Recency, pagination, stable IDs, missing transcripts, language and location filters. |
| X posts | [Monid's X search guide](https://monid.ai/blog/guides/twitter-advanced-search) documents `/free/x/search` with up to 20 results. The linked social landing page omits X. | Inspect availability for the actual workspace. Check ordering and completeness. Keep paste-a-link support independent. |
| News | [Monid News catalog](https://monid.ai/tools/news) lists Google News search by topic, language and country. | Resolve links to original publishers. Measure readable coverage and duplication separately from result count. |
| Regional interest | [Google Trends regional feeds](https://support.google.com/trends/answer/3076011?hl=en) | Confirm access and reuse terms. Label this as search interest and keep it distinct from social activity. |
| Original records | Existing [document discovery](../../android/app/src/main/java/dev/parallax/app/DocumentDiscovery.kt) and reader-supplied links | Verify the issuer, scope and supporting passage. Unreadable records remain leads. |

Each adapter should expose supported operations, filters, current availability, cost ceiling and permitted uses. A search takes a reviewed query, window, locale, cursor and limit. It returns normalized items, retrieval metadata, a continuation cursor if available, usage and any warnings. Missing features must be explicit. Never silently widen the geography, switch to a paid route or treat a failed provider as an empty result.

Use a fixed list of reviewed endpoints and validate responses against their expected schemas. A provider change should require only a new adapter and its contract tests. Keep discovery, retrieval, AI analysis and storage independent enough to turn each off.

### Example budget

The [social offer](https://monid.ai/lp/free-social-api) advertises 50 calls per hour and 200 per day across free social tools, with a wider limit of 300 free calls per day. Treat these as shared workspace limits and check current rules. The [news listing](https://monid.ai/tools/news) quotes $0.00015 per call for one Google News route. Other routes can have different billing units.

| Illustrative workload | Calculation | Result |
| --- | --- | --- |
| Social discovery | 5 topics × 4 checks/day × 4 networks × 2 pages | 160 calls/day |
| One synchronized check | 5 topics × 4 networks × 2 pages | 40 calls in the hour |
| Remaining free social capacity under these assumptions | 200 − 160 daily and 50 − 40 during a check hour | 40 daily, 10 in that hour |
| News discovery | 5 topics × 4 checks/day × 2 pages | 40 calls/day |
| News search over 30 days | 40 × 30 × $0.00015 | $0.18 |

This example excludes AI requests, transcripts, comments, additional language queries, retries, other workspace activity and hosting. One extra query per network per topic per check would add 80 calls a day even at one page each. It would exceed the illustrated free social allowance.

Default the paid limit to zero. Show the maximum calls by provider and estimated charges before starting. Track ChatGPT requests separately from Monid charges. Reserve the upper bound before each call in a shared local ledger, reconcile reported usage and conservatively count uncertain outcomes. Enforce daily and hourly limits across app tasks. Other clients may spend the same workspace balance. Provider-enforced limits take precedence. Stop paid work if the rate or remaining budget cannot be determined.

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
- **Credentials.** Prefer a reader-owned connection for the local pilot. [Monid's application guide](https://docs.monid.ai/guide/quickstart-oauth.html) describes provisioning and native OAuth with PKCE. Never ship a shared key or client secret in the APK. Keep tokens in protected device storage. Pause work and clear account-specific grants on disconnect across all tasks.
- **Minimize disclosure.** Send only reviewed search phrases, filters and necessary identifiers. Keep private notes, reading history, account tokens and unrelated topics out of provider requests. A topic can reveal sensitive interests. Offer a local-only saved draft and generic lock-screen alerts. Exclude raw queries, post bodies and credentials from diagnostics.
- **Respect content rights.** [Monid's terms](https://monid.ai/legal/terms) make use and retention dependent on provider terms. Check display, caching, model transfer, export, attribution and deletion separately before enabling each route. Default to permitted links and minimal metadata. Disable even that route if rights are unclear. Enforce expiry on stored excerpts, search indexes, generated copies and exports under app control.
- **Treat retrieved text as untrusted.** Reuse [PublicWeb](../../android/app/src/main/java/dev/parallax/app/discovery/PublicWeb.kt) for public URLs and redirect checks. Apply response limits. Keep source text separate from instructions. Models may reference supplied IDs only. They cannot trigger arbitrary fetches, purchases, notifications or changes to consent.
- **Reader control.** Show the last check, providers contacted, omitted sources, costs and next scheduled run. Provide pause, cancel, delete and disconnect. Apply revocations before another request or result commit. Recheck pending prompts when another Android task changes permissions.

## 8. Pilot and decision criteria

**Proposed 1.3 experiment.** Start with manual news discovery plus Reddit and YouTube. Include X if the documented endpoint and rights check pass. Test TikTok separately for transcript coverage. Offer editable queries, a results list separated by source type, duplicate grouping, a call estimate, cancellation and a handoff to Compare. Keep the full event page, monitoring and navigation redesign for later.

Run five paired investigations in the same time windows. Compare the pilot with manually finding an article and using the existing Parallax reader. Alternate which workflow goes first. Search in English and Portuguese where appropriate.

| Topic | Failure the test should expose |
| --- | --- |
| Brazilian central bank rate decision | Forecast confused with a vote, or a previous meeting merged into the latest decision. |
| Municipal transport policy | A local Portuguese source crowded out by large national outlets. |
| Semiconductor export restrictions | Many translations of a single wire report counted as independent confirmation. |
| A space mission launch | A scheduled launch mistaken for liftoff, followed by an outdated alert after a delay. |
| A viral claim with a later correction | A popular repost outranking the original evidence or concealing the correction. |

Before each run, record the question, region, time window and known reference documents. Review the first ten unique results against the same event definition. Have a second reviewer adjudicate uncertain origin groups and disputed claims. Record query count, delay to first usable result, total time to a cited answer, actual spend, unavailable sources and the reason each item was excluded. Report per-topic results and separate Portuguese performance. Five topics can reveal failure modes but cannot establish general accuracy.

### Proposed acceptance criteria

- **Relevance.** At least seven of the first ten unique results concern the intended event on four of five investigations. Report short result lists explicitly and count missing slots against the target.
- **Utility.** Reach a cited answer faster than the manual workflow in at least three investigations without losing a known qualifying primary source. For an unresolved question, a correctly sourced explanation of the gap counts.
- **Grounding.** Every factual briefing sentence must open a valid supporting passage in the correct revision. Reviewers check meaning as well as reference validity. Any invented citation or unsupported corroboration blocks expansion.
- **Independence.** Replays of syndication, translated copies and reposts must preserve a shared origin. Test one article covering two events and two reports agreeing on one claim while disagreeing on another.
- **Safety and cost.** Zero unapproved paid calls, cross-account sends, post-cancellation writes or disclosures of private notes. Simulate exhausted quota, pagination loops, revoked access, process death, malformed output, provider removal and source expiry with fixtures.
- **Compatibility.** On Android 10 and 15, test an upgrade with saved 1.2 stories, offline reading, TalkBack, large text, opening a public link, sharing from X, Compare, Ask, PDF prompts and deletion. Disabling discovery must leave those workflows intact.

If social search adds noise without surfacing earlier leads, original evidence or material disagreements, keep it optional and lead with news. If provider quality or rights fail, retain the manual reader and evaluate another adapter before expanding.

## 9. Delivery options and open questions

The sequence below is a planning proposal. Only the pilot decision is requested here.

| Candidate milestone | Deliverable | Condition for proceeding |
| --- | --- | --- |
| 1.3 | Explore pilot and comparison handoff | Confirm route access, permitted uses and budget controls. |
| 1.4–1.5 | Multi-source event pages, claim citations and origin groups | Pilot meets relevance and utility goals. Evidence tests pass before presenting synthesized claims. |
| 1.6–1.7 | Followed topics, incremental checks and Today | Demonstrate bounded refresh costs, reliable cancellation and useful changes between runs. |
| 1.8–1.9 | Regional trends, correction alerts and monitoring controls | Establish comparable baselines and review missed corrections and noisy alerts. |
| 2.0 | Decide whether Today becomes the default entry point | Readers repeatedly prefer the briefing and can still reach the original article workflow easily. |

**Alternatives considered**

- **Always select the highest-ranked article as the reference.** Fast to implement, but its omissions and framing would shape every investigation. Let the reader select a reference during the pilot and use source-independent claims in the event model.
- **Run a shared backend from day one.** It could deduplicate work and improve scheduling across users. It would also centralize sensitive interests, content rights management and billing. Revisit only if device scheduling, provisioning or cost measurements justify it.
- **Generate a feed directly from search summaries.** This reduces retrieval time but makes quotations, corrections and source relationships difficult to audit. Show a link list first while evidence is collected.

**Questions for review**

1. Should the first pilot prioritize Brazil and Portuguese coverage or give equal weight to Brazil and international reporting?
2. Is connecting a personal Monid account acceptable for the pilot? If native provisioning is unavailable, should the pilot remain fixture-only until a suitable provider is available?
3. Which improvements justify recurring checks for readers — earlier reporting, corrections, fewer duplicate stories or faster access to primary sources?
4. Should discussion-only events appear in Today with a clear label, or stay in Explore by default? The proposed default is Explore.
