# Parallax

Save a link or paste a passage. Parallax follows the story, shows what changed since your last visit and lets you check each claim against the text it came from. Run it locally for one reader or [host private desks](docs/operations.md#private-desks) for invited Google accounts at one URL.

![Overview of a fictional story about a database licence change](docs/screenshots/light-overview.png)

## Read a story

* **Overview** explains the story, recent developments, upcoming events and open questions. On a phone, collapse the recap and keep the unread count in view.
* **Timeline** puts events in order. Open a citation to see the original passage. **Positions** groups viewpoints and **Discussion** keeps reactions separate from reporting.
* **Ask** starts with the material already on the desk. With *Search the web if needed* enabled, an uncovered detail can trigger a targeted lookup. Additional evidence carries a *From the web* label. Turn this off to keep the answer within the story.
* Follow a story for background updates. Install the site from a supporting browser to open it like an app and share links into the save field.

<p>
  <img src="docs/screenshots/mobile-overview.png" width="300" alt="Phone showing the latest updates and a collapsible recap">
  <img src="docs/screenshots/mobile-web-answer.png" width="308" alt="Ask showing a separately cited web answer on a phone">
</p>

These examples use invented stories. Generated summaries can miss context or misread sources. Check the quoted text before relying on a claim.

## Run on Linux or WSL

Use Bash, npm and [Node 24](server/.node-version). For AI features, install the [Codex CLI](https://github.com/openai/codex) and sign in with an account that can use the configured models. The server image uses CLI 0.180.0. For search and social retrieval, put a [Monid](https://monid.ai) key in `~/.config/parallax/retrieval.env` as a single line `MONID_API_KEY=your-key`. Keep the file private.

```sh
git clone https://github.com/andrepaim/parallax.git
cd parallax
codex login
./parallax
```

Open [your local desk](http://127.0.0.1:4747). The launcher installs locked dependencies on first use and compiles the server. Keep it running for updates. Local access has no login, so keep the listener on loopback. In WSL, `./parallax autostart on` installs a Windows startup shortcut. Use `off` to remove it.

To explore without accounts, run the [fictional demo](docs/development.md#demo). To reach a private desk from other devices, follow the [VPS guide](docs/deployment.md).

## Project guide

| I want to… | Start here |
| --- | --- |
| Understand the reader, worker and evidence model | [Architecture](docs/architecture.md) |
| Run tests or capture screenshots | [Development](docs/development.md) |
| Use the HTTP interface | [API v1](docs/api.md) |
| Understand what leaves the machine | [Privacy and retention](docs/privacy.md) |
| Install, release or deploy | [Deployment](docs/deployment.md) |
| Check health, back up, restore or roll back | [Operations](docs/operations.md) |

[GPL-3.0-only](LICENSE). Parallax is an independent project. The interface uses Newsreader and Schibsted Grotesk via Google Fonts.
