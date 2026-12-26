<div align="center">
  <img src="docs/icon.svg" width="96" height="96" alt="Two overlapping squares in Parallax blue">
  <h1>Parallax</h1>
  <p><strong>Paste a link. See how the story unfolded and who sees it differently.</strong></p>
  <p>An open-source web app that runs on your own PC. It turns a post or an article into a timeline with the distinct points of view, and keeps it up to date.</p>
  <p>
    <img src="https://img.shields.io/badge/runs_on-your_PC-2346A3" alt="Runs on your PC">
    <img src="https://img.shields.io/badge/JDK-17_to_23-2346A3" alt="JDK 17 to 23">
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-2346A3" alt="GPL 3.0 only"></a>
  </p>
  <p><a href="#start-it"><strong>Start&nbsp;it</strong></a> · <a href="#what-you-can-do">What&nbsp;you&nbsp;can&nbsp;do</a> · <a href="#your-data">Your&nbsp;data</a> · <a href="desk/README.md">Desk&nbsp;guide</a> · <a href="#android-app-legacy">Android&nbsp;(legacy)</a></p>
</div>

You see a post about something that is happening. Paste its link into Parallax and carry on reading. In the background it finds the reporting and the discussion, works out what happened when, and groups what people think about it, in their own words.

<p align="center">
  <a href="docs/screenshots/desk/timeline.png"><img src="docs/screenshots/desk/timeline.png" width="100%" alt="A story about a database that changed its licence. A timeline runs from a planned release down to the first announcement, with quotes under the events, three points of view on the right, and new items in yellow"></a>
</p>

<p align="center">
  <a href="docs/screenshots/desk/positions.png"><img src="docs/screenshots/desk/positions.png" width="49%" alt="Positions starts from the disputed question and shows three positions side by side, each with its own quotes"></a>
  <a href="docs/screenshots/desk/quote.png"><img src="docs/screenshots/desk/quote.png" width="49%" alt="A panel shows a quote highlighted between the sentences around it, with a link to the original and a way to move it to another position"></a>
</p>

The story in these pictures is invented.

## What you can do

- **Save by pasting.** Links to X, Reddit, Hacker News and news articles work, several at once if you like. If a site refuses access, paste the text instead.
- **Read the timeline.** Newest first, including what is planned, with a mark where the post you saved fits in.
- **Follow one point of view.** Pick it beside the timeline to see when its supporters spoke.
- **Compare positions.** Parallax groups up to three. The second view starts from the question people disagree on. It also shows what they agree on, what is still unanswered, and where sources give different facts.
- **Ask about the story.** Answers come only from what Parallax has read, each with its quote. If the sources do not say, the answer tells you so.
- **Open any item.** See what happened, where to read about it, and how it relates to the post or article you saved.
- **Check every quote.** Select it to see the sentences around it and open the original. If a source’s quote is under the wrong position, move it.
- **Look up a word.** Text can be selected everywhere, so a dictionary extension works on quotes, summaries and answers.
- **Come back to what changed.** Parallax checks each story again every six hours for three days, then daily, then weekly once it goes quiet. New items are yellow, and changed stories come first.

In a test with ten real links, the first timeline appeared within 30 seconds each time. A complete story takes two to three minutes.

## Start it

You need:

- a JDK, version 17 to 23
- the [Codex CLI](https://github.com/openai/codex), signed in with `codex login`. It uses your ChatGPT plan
- a [Monid](https://monid.ai) key for searching, saved as `MONID_API_KEY=…` in `~/.config/parallax/retrieval.env`. Parallax uses only its free routes

```bash
git clone https://github.com/andrepaim/parallax.git
```

```bash
parallax/desk/parallax
```

Open <http://127.0.0.1:4747> and paste a link anywhere on the page. The first start builds the app. Stories update while it runs, and overdue ones are checked at the next start. Inside WSL, `desk/parallax autostart` starts it whenever you sign in to Windows.

It has been tested on Linux inside WSL 2, with the browser on Windows. The [desk guide](desk/README.md) covers other ports, checks and measurements.

## How it stays honest

- **Quotes are never generated.** The AI points to sentences by number, and the page shows the stored sentence. A number that does not exist is discarded.
- **Comments are not sources.** What people say on X, Reddit and Hacker News is labelled as discussion and counted separately.
- **No invented sides.** If the sources show no disagreement, Parallax says so.
- **Copies count once.** Several sites repeating the same report are one source.

The headline, summaries, event descriptions and grouping are written by AI and can be wrong. Select a summary or an event to read the sentences behind it. Parallax can also miss reports.

## Your data

Parallax has no hosted service. Stories stay in `~/.local/share/parallax/desk.db`, which only your account can read, and the page is served only to your PC.

| To | What is sent |
| --- | --- |
| Monid | Search phrases, links to X and Reddit posts, and links of pages that need a remote browser |
| OpenAI, through Codex | Text, titles and dates of the pages, comments and pasted text being compared, and the questions you ask. Web search receives only the topic and its search phrases |
| Publishers and X | Requests for their public pages and posts |
| Algolia, which runs Hacker News search | Search words and thread numbers |
| Google Fonts | A request for the two typefaces |

Daily limits for searches and AI requests are under **Settings**.

## Android app (legacy)

Parallax began as an Android news reader that compares how publishers cover one article. That app is now the legacy interface. It still works, and its [signed releases](https://github.com/andrepaim/parallax/releases) stay available, but no new features are planned for it. It keeps its own data and does not share stories with the web app.

The [Android guide](android/README.md) covers installation, every feature, privacy, building and releases.

## Develop

```bash
cd desk && ./gradlew test
```

The tests make no outside requests. The desk shares its article reader with the Android app, so run both test suites after changing it.

| Folder | What it holds |
| --- | --- |
| [`desk/`](desk/README.md) | The web app: a Kotlin server and a page without a framework |
| [`android/`](android/README.md) | The legacy Android app, and the article reader both use |
| [`docs/`](docs) | The desk's [plan](docs/plans/desk.md) and [interface design](docs/design/desk.html), and earlier plans and release notes |
| Repository root | The [Pronto reference reader](android/README.md#pronto-reference-reader) for the original Android design |

## License and credits

Parallax is licensed under the [GNU General Public License v3.0 only](LICENSE). The credits for the Android app are in [its guide](android/README.md#license-and-credits).

Parallax is an independent project, not affiliated with or endorsed by OpenAI, Monid or any publisher or social network. ChatGPT is a trademark of OpenAI.
