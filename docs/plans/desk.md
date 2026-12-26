# Parallax desk · Build plan

**Status: interface agreed on 26 December 2026. Nothing is built yet.** [Interface design](../design/desk.html) (open the file in a browser) · [Topic discovery RFC](topic-discovery-rfc.md) · [S22 measurements](paired-s22-2026-12-25.md)

## What we are building

A web app that runs on the reader's PC. The reader pastes a link to a post or an article and carries on reading. A background process finds the related reporting and discussion, builds a timeline, groups the distinct points of view and keeps the story up to date.

Agreed in the design review:

- A story opens on Timeline, newest first, with the points of view beside it. Positions is the second view.
- Comments from X, Reddit and Hacker News count as points of view. They are labelled as discussion and counted separately from sources.
- Saving starts with pasted links. Pasted text is the fallback when a site refuses access. A browser extension comes later.
- The desk is a list, with changed stories first.

Defaults that can still change: short summaries with quotes, changes shown only on the desk, and summaries in the language of the saved post.

The Android app stays as it is. This plan adds no features to it.

## Why 2.0 is slow, and what changes

2.0 runs each step after the previous one ends and shows the result at the end. Search is the largest measured part.

| Two searches for one topic, S22 trial | Fastest and slowest of six runs |
| --- | --- |
| ChatGPT web search | 97.8 to 134.5 seconds |
| TinyFish news through Monid | 4.9 to 13.0 seconds |

Three changes follow:

1. **TinyFish finds the first sources.** ChatGPT web search runs afterwards and adds to the story. It is still needed: in the trial it found the official Pix records that TinyFish missed.
2. **Every step saves and shows its own result.** The first timeline uses page dates and headlines, so it does not wait for the AI to compare anything.
3. **Pages are read in parallel**, up to eight at a time and one per site. 2.0 reads three.

Targets from the design, to be tested in step 0:

| After saving | On screen | Needs |
| --- | --- | --- |
| Right away | The link, then the post itself | One page read |
| 10 seconds | Topic and list of sources | One short AI request to name the topic, one search |
| 30 seconds | First timeline | Page reads and their dates |
| 90 seconds | Events, quotes and points of view | Two AI requests |
| Later | Official records, comments, updates | Slower searches |

A post such as "Today I learned they belong to a pricing strategy" does not name its subject. That is why naming the topic needs an AI request. For an article, the search can start from the headline without waiting.

## Structure

```text
Browser ── http://127.0.0.1:4747 ── Desk server (Kotlin, JVM)
                                      ├─ Web pages and API
                                      ├─ Job queue ── search, read, compare, refresh
                                      └─ SQLite file in ~/.local/share/parallax
```

- **One process, started with one command.** It serves the page and runs the background jobs. Stories update while it is running. After the PC has been off, it checks the stories that are overdue.
- **SQLite holds stories and jobs.** A job interrupted by a restart continues from the last finished step.
- **The page receives updates through server-sent events.** It uses plain HTML, CSS and JavaScript taken from the design, with no build step.
- **The code lives in a new `desk/` Gradle build.** It compiles the shared 2.0 files from their current location, so there is one copy of each.

### What we reuse from 2.0

All the files below compile on a plain JVM 21 without Android, once the small changes listed after the table are made. Eleven of their existing test classes ran there and all 88 tests passed. They cover the page reader, X posts, source comparison, quote checks and most of the ChatGPT connection. `ChatGptAccount`, `AuthSession`, `DocumentDiscovery`, `SourceConnections` and `Evolution` have only been compiled. No live sign-in, search or page read was tried.

| Existing code | Use on the desk |
| --- | --- |
| `ArticleText`, `StructuredDate`, `PublicWeb`, `PublicationDates` | Read a page, find its date, refuse private addresses |
| `XPost` | Read one public X post |
| `ChatGptAccount`, `AuthSession`, `LoopbackCallbackServer`, `SubscriptionProvider` | Sign in with ChatGPT and send requests |
| `Discovery`, `DocumentDiscovery`, `SourceConnections` | Detect copied reports, find official records |
| `PerspectiveAnalysis`, `Evolution` | The method for checking that each quote exists, and for comparing versions |

Small Android changes make this possible, with no change in behaviour: move the shared data classes out of `Models.kt` and `Account.kt`, the browser launcher out of `AccountController.kt`, the storage interface out of `TokenVault.kt` and one constant out of `History.kt`. The full Android tests must pass afterwards. They need the Android SDK.

### What is new

- The server, job queue, database and web page.
- A Monid search client. The request format is already in `tools/retrieval/collect.py`. The key stays in `~/.config/parallax/retrieval.env`.
- Points of view. 2.0 finds the angle, speakers and wording of each report. It does not group people by the position they hold.
- Readers for Reddit and Hacker News discussions.
- Token storage for the PC. Android protects the ChatGPT token with the phone's Keystore. The desk will use a file that only the user's account can read, which is weaker protection.

## How a story is built

| Step | Input | Saved result |
| --- | --- | --- |
| 1. Open | Pasted link or text | Post or article with numbered sentences |
| 2. Name | Its text | Topic, search phrases, people and organisations |
| 3. Search | Search phrases | Candidate links with dates |
| 4. Read | Links | Pages, dates, copies marked, failures with a reason |
| 5. Order | Page dates | First timeline |
| 6. Group | Sentences | Events, each linked to the sentences that support it |
| 7. Positions | Sentences and comments | The disputed question, up to three positions, what is agreed, what is unanswered |
| 8. Extend | Topic | Official records and further sources from ChatGPT web search |

Rules for steps 6 and 7:

- The AI returns sentence numbers for quotes, never quote text. The page shows the stored sentence. A number that does not exist is discarded.
- Every summary links to the sentences behind it. Without them it is not shown.
- An event uses the date it happened when a source states it. Otherwise it is labelled with the publication date.
- If the sources hold one position, the points of view column is hidden.
- Identical comments count once, and one person counts once per position. The count covers the comments that were read, and the page says so.
- Page text goes to the AI as data. These requests have no tools, so text on a page cannot make the AI open a link or run a command.

### Keeping it up to date

- Check every six hours for the first three days, then daily. After 14 days without news, check weekly.
- Search only for the period since the last check. Send only new sentences to the AI, with the existing events and positions.
- Existing events and positions keep their identity, so colours do not change between visits.
- New items stay yellow until the reader has opened the story.
- An update never removes a good result because a later search returned less.

### Limits

Saving a story is the go-ahead for its searches and AI requests. Settings hold a daily limit for each. Monid's limits belong to each provider behind it. The one for X and Reddit allows 50 calls an hour and 200 a day on the routes used here. The one for search allows 30 searches a minute, 500 an hour, and 1,000 rendered pages a day. The desk counts its calls, stops before those limits and never switches to a paid route. The page shows when a limit has delayed an update.

### Protecting the local server

- Listen only on `127.0.0.1` and reject requests with another `Host`.
- Reject changes whose `Origin` is not the desk, so other websites cannot add or delete stories.
- Insert source text as text, never as HTML. The design mock builds HTML from fixed sample strings, so that code cannot be copied as it is.
- Keep the Monid key and ChatGPT token out of the page, the logs and the database.

## Order of work

### Step 0. Test the risky parts on the PC

A command-line test with ten real links chosen by the reader: three from X, three from Reddit, two from Hacker News and two articles. It must run on the reader's PC, because sites respond differently to a cloud server.

| Question | Continue as planned if | Otherwise |
| --- | --- | --- |
| Can the first timeline appear in 30 seconds? | It does for 7 of 10 links | Show the measured time and revise the target |
| Does TinyFish find the story? | At least 3 readable, relevant sources for 7 of 10 | Start both searches together |
| Can the PC read enough pages? | At least half of the links found | Improve the reader first |
| Can we read Reddit posts and comments? | 2 of 3 through Monid | Pasted text until the extension exists |
| Can we read replies on X? | Any reliable free route | Show only the saved post and posts quoted in articles |
| Does the Hacker News search service return full threads? | Both links | Read the public thread page |
| Does ChatGPT sign-in work from the PC, including inside WSL? | Sign-in, one request and a restart all work | Use the Codex CLI with its tools disabled |

Page access is a known risk. In the S22 trial, 11 of 78 pages that opened on the phone were refused on the desktop.

### Step 1. Paste a link and see a timeline

Server, database, job queue, desk list, and steps 1 to 5 of the story. Includes pasted text, several links at once, duplicates, Undo and a clear reason for each failure.

**Done when** the reader can save the ten test links, close the tab, restart the server, and find every story with a first timeline or a stated reason.

### Step 2. Events with quotes

Grouping, summaries, the source panel, copies and official records.

**Done when** every quote on the page matches its source exactly, and the reader finds no wrongly merged events in the ten stories.

### Step 3. Points of view

The points of view column, following one through time, and the Positions view. News sources only.

**Done when** the reader agrees with the positions on 7 of 10 stories, and a story with one position shows no invented second one.

### Step 4. Discussion

Hacker News, then Reddit, then X if step 0 found a route. Grouping, labels and separate counts.

**Done when** comment counts can be traced to the comments that were read, and none counts as a source.

### Step 5. Updates

Scheduled checks, yellow items, changed stories first, call limits.

**Done when** the desk has run for a week and shows real changes without repeats, within the limits.

### After that

The browser extension, then a question box on the story. Collections, exports and publisher profiles stay out until the reader misses them.

## Tests

- The page reader, dates, quote checks, copy detection and job recovery have automated tests with saved pages. They make no network requests.
- A browser test covers saving, both story views, light and dark themes and a narrow window.
- The ten stories from step 0 are kept outside Git, because they contain other people's text. They are run again before each step is accepted.

## Decisions to confirm

1. **Kotlin for the server.** It reuses the tested 2.0 code. The PC needs Java 17 or later.
2. **ChatGPT sign-in for the AI.** It uses the same subscription as the Android app and gives web pages no way to trigger actions. The Codex CLI is the fallback.
3. **Plain HTML instead of a Pronto screen.** The Pronto reader in this repository is a static example without a server. Pronto was not installed where this plan was written, so its reference was not consulted. Check it before step 1 if the desk should use Pronto.
4. **"HackerRank" was read as Hacker News.** Correct this if it meant the coding site.
