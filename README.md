<div align="center">
  <img src="docs/icon.svg" width="96" height="96" alt="Two overlapping squares in Parallax blue">
  <h1>Parallax</h1>
  <p><strong>Paste a link. See how the story unfolded and who sees it differently.</strong></p>
  <p>Parallax turns a post or an article into a timeline, groups different points of view and keeps the story up to date. Run it on your PC or try the self-hosted preview on your own VPS.</p>
  <p>
    <a href="#on-your-pc"><img src="https://img.shields.io/badge/PC-JDK_17_to_23-2346A3" alt="PC with JDK 17 to 23"></a>
    <a href="#on-your-own-vps-preview"><img src="https://img.shields.io/badge/VPS-Docker_preview-2346A3" alt="VPS preview with Docker"></a>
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
- **Start with Overview.** Read the summary, recent developments and open questions. Select a numbered source to see the supporting passage. When you return, the yellow panel shows what changed.
- **Read the timeline.** Newest first, including what is planned, with a mark where the post you saved fits in.
- **Follow one point of view.** Pick it beside the timeline to see when its supporters spoke.
- **Compare positions.** Parallax groups up to three. The Positions tab starts from the question people disagree on. It also shows what they agree on, what is still unanswered, and where sources give different facts.
- **Ask about the story.** Answers come only from what Parallax has read, each with its quote. If the sources do not say, the answer tells you so.
- **Open any item.** See what happened, where to read about it, and how it relates to the post or article you saved.
- **Check every quote.** Select it to see the sentences around it and open the original. If a source’s quote is under the wrong position, move it.
- **Look up a word.** Text can be selected everywhere, so a dictionary extension works on quotes, summaries and answers.
- **Come back to what changed.** Parallax checks each story again every six hours for three days, then daily, then weekly once it goes quiet. New items are yellow, and changed stories come first.

In a PC test with ten real links, the first timeline appeared within 30 seconds each time. A complete story took two to three minutes.

## Start it

### On your PC

The local desk listens on `127.0.0.1` and opens without Google sign-in. You’ll need the following to build stories.

- a JDK, version 17 to 23
- the [Codex CLI](https://github.com/openai/codex), signed in with `codex login`. It uses your ChatGPT plan
- a [Monid](https://monid.ai) key for searching, saved as `MONID_API_KEY=…` in `~/.config/parallax/retrieval.env`. Parallax uses only its free routes

```bash
git clone https://github.com/andrepaim/parallax.git
cd parallax
desk/parallax
```

Open <http://127.0.0.1:4747> and paste a link anywhere on the page. The first start builds the app. Stories update while it runs, and overdue ones are checked at the next start. Inside WSL, `desk/parallax autostart` starts it whenever you sign in to Windows.

It has been tested on Linux inside WSL 2, with the browser on Windows. The [desk guide](desk/README.md) covers other ports, checks and measurements.

### On your own VPS (preview)

The deployed desk runs the TypeScript API and web page in separate containers behind Traefik. Use the [deployment workflow](deploy/README.md#deploy-typescript-from-github-actions) for updates. Keep the Kotlin fallback stopped while TypeScript is running.

For a **new installation** the following steps start the bundled Kotlin preview to configure Google sign-in and the initial volumes. Parallax grants access only to the verified Gmail address you configure.

1. Point a hostname at your VPS. The [deployment guide](deploy/README.md) assumes Docker Compose and an existing Traefik instance running in host network mode with the Docker provider enabled.
2. [Set up Google sign-in](desk/README.md#google-sign-in-on-the-vps) with your hostname and owner address. Keep the OAuth client file and owner address outside the repository.
3. From the repository root on the VPS, replace the example hostname and run the preview.

   ```bash
   host=desk.example.com
   bash deploy/preview.sh "$host" validate
   bash deploy/preview.sh "$host" up
   ```

Open your HTTPS address and sign in with Google. You should see an empty desk. [Connect Monid for search and Codex for AI answers](deploy/README.md#connect-monid-after-testing-google-sign-in) separately.

**Before switching hosts**, stop the PC desk and [check recent usage](desk/PHASE0.md#with-accounts). Each installation counts requests independently. If you can’t reconcile the totals, leave both idle for 24 hours before starting live work.

Once the preview works, follow the [TypeScript migration instructions](deploy/README.md#before-promotion).

## How it stays honest

- **Quotes are never generated.** The AI points to sentences by number, and the page shows the stored sentence. A number that does not exist is discarded.
- **Comments are not sources.** What people say on X, Reddit and Hacker News is labelled as discussion and counted separately.
- **No invented sides.** If the sources show no disagreement, Parallax says so.
- **Copies count once.** Several sites repeating the same report are one source.

The headline, summaries, event descriptions and grouping are written by AI and can be wrong. Select a summary or an event to read the sentences behind it. Parallax can also miss reports.

## Your data

Stories stay on the machine running the desk. The PC and VPS databases do not sync.

| Where you run Parallax | Where stories are stored |
| --- | --- |
| PC | `~/.local/share/parallax/desk.db` by default |
| VPS preview | `/data/parallax/desk.db` in the `parallax-preview_data` Docker volume, which survives `preview.sh down` |

Parallax contacts these services as you use it.

| To | What is sent |
| --- | --- |
| Monid | Search phrases, links to X and Reddit posts, and links of pages that need a remote browser |
| OpenAI, through Codex | Text, titles and dates of the pages, comments and pasted text being compared, and the questions you ask. Web search receives only the topic and its search phrases |
| Publishers and X | Requests for their public pages and posts |
| Algolia, which runs Hacker News search | Search words and thread numbers |
| Google sign-in (VPS only) | A request to verify your identity and email address. No story text is sent for sign-in |
| Google Fonts | A request for the two typefaces |

Daily limits for searches and AI requests are under **Settings**.

## Android app (legacy)

Parallax began as an Android news reader that compares how publishers cover one article. That app is now the legacy interface. It still works, and its [signed releases](https://github.com/andrepaim/parallax/releases) stay available, but no new features are planned for it. It keeps its own data and does not share stories with the web app.

The [Android guide](android/README.md) covers installation, every feature, privacy, building and releases.

## Develop

The [TypeScript server](desk/server/README.md) runs on Node 24. The standalone browser client uses plain JavaScript, HTML and CSS. See the [isolated rehearsal](deploy/README.md#rehearse-without-accounts) and [migration plan](docs/plans/backend-split.md#rehearsal-switch-and-rollback) for testing and rollback.

```bash
cd desk/server && npm ci --ignore-scripts && npm test
```

Run the current Kotlin reference tests from the repository root.

```bash
cd desk && ./gradlew test
```

The tests make no outside requests. The desk shares its article reader with the Android app, so run both test suites after changing it.

| Folder | What it holds |
| --- | --- |
| [`desk/`](desk/README.md) | The TypeScript server, standalone web page and Kotlin reference |
| [`deploy/`](deploy/README.md) | Docker Compose, Traefik routing and the VPS preview script |
| [`android/`](android/README.md) | The legacy Android app, and the article reader both use |
| [`docs/`](docs) | The desk's [plan](docs/plans/desk.md) and [interface design](docs/design/desk.html), and earlier plans and release notes |
| Repository root | The [Pronto reference reader](android/README.md#pronto-reference-reader) for the original Android design |

## License and credits

Parallax is licensed under the [GNU General Public License v3.0 only](LICENSE). The credits for the Android app are in [its guide](android/README.md#license-and-credits).

Parallax is an independent project, not affiliated with or endorsed by OpenAI, Monid or any publisher or social network. ChatGPT is a trademark of OpenAI.
