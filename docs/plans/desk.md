# Parallax desk · Build plan

**Status: step 0 met every goal on 26 December 2026, and steps 1 to 5 are built. The checks that need the reader or a week of use are still open.** [Interface design](../design/desk.html) (open the file in a browser) · [Topic discovery RFC](topic-discovery-rfc.md) · [S22 measurements](paired-s22-2026-12-25.md)

## What we are building

A web app that runs on the reader's PC. The reader pastes a link to a post or an article and carries on reading. A background process finds the related reporting and discussion, builds a timeline, groups the distinct points of view and keeps the story up to date.

Agreed in the design review:

- A story opens on Timeline, newest first, with the points of view beside it. Positions is the second view.
- Comments from X, Reddit and Hacker News count as points of view. They are labelled as discussion and counted separately from sources.
- Saving starts with pasted links. Pasted text is the fallback when a site refuses access. The reader later decided against a browser extension.
- The desk is a list, with changed stories first.

Defaults that can still change: short summaries with quotes, changes shown only on the desk, and summaries in the language of the saved post.

The web app is now Parallax’s official interface, and the Android app is the legacy one. This plan adds no features to it.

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

| Existing code | Use on the desk |
| --- | --- |
| `ArticleText`, `StructuredDate`, `PublicWeb`, `PublicationDates` | Read a page, find its date, refuse private addresses |
| `XPost` | Read one public X post |
| `CancellableCall` | Stop a request when its story is removed |

One Android change makes this possible, with no change in behaviour: `Article` moved from `Models.kt` to its own file. The desk build compiles these files and their tests from the Android folder, so there is one copy of each.

The ChatGPT connection, `Discovery`, `PerspectiveAnalysis` and `Evolution` are not used. The Codex CLI replaced the connection, and the desk compares sentences by number instead of by text.

### What is new

- The server, job queue, database and web page.
- A Monid search client. The request format is already in `tools/retrieval/collect.py`. The key stays in `~/.config/parallax/retrieval.env`.
- Points of view. 2.0 finds the angle, speakers and wording of each report. It does not group people by the position they hold.
- Readers for Reddit and Hacker News discussions.
- Requests to the Codex CLI, which is already signed in on the PC. The desk stores no ChatGPT token.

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
| 8. Extend | Topic | Official records and further sources from web search in Codex |

Rules for steps 6 and 7:

- The AI returns sentence numbers for quotes, never quote text. The page shows the stored sentence. A number that does not exist is discarded.
- Every summary links to the sentences behind it. Without them it is not shown.
- An event uses the date it happened when a source states it. Otherwise it is labelled with the publication date.
- If the sources hold one position, the points of view column is hidden.
- Identical comments count once, and one person counts once per position. The count covers the comments that were read, and the page says so.
- Page text goes to the AI as data. These requests run with tools disabled in an empty folder, and an answer that used a tool anyway is discarded. Web search receives only the topic, never page text.

### Keeping it up to date

- Check every six hours for the first three days, then daily. After 14 days without news, check weekly.
- Search only for the period since the last check. Send only new sentences to the AI, with the existing events and positions.
- Existing events and positions keep their identity, so colours do not change between visits.
- New items stay yellow until the reader has opened the story.
- An update never removes a good result because a later search returned less.

### Limits

Saving a story is the go-ahead for its searches and AI requests. Settings show the last 24 hours of AI usage and let the reader set a daily search limit. Codex enforces account limits. Monid's limits belong to each provider behind it. The one for X and Reddit allows 50 calls an hour and 200 a day on the routes used here. The one for search allows 30 searches a minute, 500 an hour, and 1,000 rendered pages a day. The desk counts its calls, stops before those limits and never switches to a paid route. The page shows when a limit has delayed an update.

### Protecting the local server

- Listen only on `127.0.0.1` and reject requests with another `Host`.
- Reject changes whose `Origin` is not the desk, so other websites cannot add or delete stories.
- Insert source text as text, never as HTML. The design mock builds HTML from fixed sample strings, so that code cannot be copied as it is.
- Keep the Monid key out of the page, the logs and the database.

## Order of work

### Step 0. Test the risky parts on the PC

A command-line test with ten real links: three from X, three from Reddit, two from Hacker News and two articles. It must run on the reader's PC, because sites respond differently to a cloud server.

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

All ten links met the goals in the middle column, except for the sign-in question. The reader chose the Codex CLI, so sign-in was not tested. The results stay outside Git with the stories.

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

The question box on the story is built. The reader decided against the browser extension. Collections, exports and publisher profiles stay out until the reader misses them.

## Tests

- The page reader, dates, quote checks, copy detection and job recovery have automated tests with saved pages. They make no network requests.
- A browser test covers saving, both story views, light and dark themes and a narrow window.
- The ten stories from step 0 are kept outside Git, because they contain other people's text. They are run again before each step is accepted.

## Decisions

1. **Kotlin for the server.** It reuses the tested 2.0 code. The PC needs a JDK, version 17 or later.
2. **The Codex CLI for the AI**, chosen by the reader on 26 December 2026. It uses the ChatGPT plan it is signed in with.
3. **Plain HTML instead of a Pronto screen.** The design is already HTML and CSS, and the page needs no build step.
4. **"HackerRank" was read as Hacker News.** Still to be confirmed by the reader.
5. **Limits count for each provider.** Social calls stop at 45 an hour and 180 a day, a little before Monid's own limits.
