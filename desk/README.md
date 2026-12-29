# Parallax desk

The VPS runs the Node 24 server. See [TypeScript setup and tests](server/README.md) and [deployment](../deploy/README.md). The instructions below cover the Kotlin reference.

Run the desk on your PC or try the [VPS preview](../deploy/README.md). Paste a link to a post or an article and carry on reading. Parallax builds a timeline of the story, shows the distinct points of view in their own words, and keeps both up to date.

## Read a story

Stories open in **Overview**. As reporting arrives, recent articles give way to the latest developments. Plans appear separately under **Coming up**. The numbers beside a claim open supporting passages and match the articles in **Sources**. **Discussion** keeps comments separate from reporting.

Opening a story marks it seen across devices. **Since your last visit** keeps the updates highlighted while you read. **Mark as read** clears those highlights for this visit and **Undo** restores them. On phones, tap the heading to collapse the recap. The count stays visible and the browser remembers your preference.

On a phone, **Ask about this story** stays at the bottom while you scroll. A suggestion fills the question box. You can edit it before sending. Close the panel to keep reading without losing your draft.

On the TypeScript desk, **Search the web if needed** is on by default. Ask starts with the story. If a public fact is missing, you can read the first part of the answer while Parallax looks for that detail. Tap a statement marked **From the web** to see the quoted passage and open the original page. These excerpts stay with the answer and leave the story’s timeline and sources unchanged.

Uncheck the box to use only the story and its discussion. The browser remembers your choice. **Ask again** uses the current setting, including for older questions.

## Start it

```bash
desk/parallax
```

Then open <http://127.0.0.1:4747>. Stories update while it is running, and overdue ones are checked at the next start. Press Ctrl+C to stop. Choose another port with `desk/parallax serve 4748`.

Inside WSL, this starts the desk whenever you sign in to Windows, without a window:

```bash
desk/parallax autostart
```

`desk/parallax autostart off` undoes it. Messages go to `~/.local/share/parallax/desk.log`. It starts whatever version is in this folder at that moment.

It needs:

- a JDK, version 17 to 23
- the [Codex CLI](https://github.com/openai/codex), signed in with `codex login`. It uses your ChatGPT plan
- a Monid key as `MONID_API_KEY=…` in `~/.config/parallax/retrieval.env`, readable only by you

## Google sign-in on the VPS

The local default remains `127.0.0.1`. Set `PARALLAX_ORIGIN` to the exact public HTTPS origin, for example `https://desk.example.com`, to require Google sign-in. Inside Docker, set `PARALLAX_BIND=0.0.0.0` and keep the application port unpublished. The server refuses this bind without an origin and valid configuration.

1. In [Google Auth Platform](https://console.cloud.google.com/auth/clients), create a **Web application** named **Parallax**. Leave JavaScript origins empty and the AI agent option unchecked. For a personal Google account use an external audience and add the owner as a test user while testing.
2. Register exactly `https://desk.example.com/api/v1/auth/google/callback`, substituting your hostname. Download the web client JSON after saving the callback. This [server-side Google flow](https://developers.google.com/identity/openid-connect/openid-connect) requests only `openid email`.
3. Place the downloaded JSON at `~/.config/parallax/google/client.json` and a single personal Gmail address at `~/.config/parallax/google/owner-email`. Keep the directory private (0700) and the files readable only by their owner (0600). Keep both files outside Git and the build context. For Docker, provision read-only copies at `/config/parallax/google/` readable by UID 10001. With a custom `XDG_CONFIG_HOME`, use its `parallax/google/` directory.
4. Configure Traefik to terminate HTTPS, preserve the hostname and forward all API paths unchanged. Omit callback queries, cookies and credentials from logs. Apply rate limits to the sign-in endpoints. Before exposing private data, check that an anonymous API request returns 401 and only the configured account can sign in.

The server [verifies the Google ID token](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) and checks the verified email. It trusts no identity headers from the proxy. Select **Settings → Sign out of Parallax** to end the current session. Sessions expire after 12 hours or when the server restarts. Restart after changing the owner. Google sign-in is independent of the Codex and Monid accounts.

## What leaves the desk

| To | What |
| --- | --- |
| Monid, free routes only | Search phrases, including keywords derived from questions when web search is enabled, links to X and Reddit posts, and links of pages that need a remote browser |
| Codex | Text, titles and dates of the pages, comments and pasted text it compares, and the questions you ask. Web search receives only the topic and its search phrases |
| Publishers and X | Requests for their public pages and posts |
| Algolia, which runs Hacker News search | Search words and thread numbers |
| Google sign-in (VPS only) | A request to verify your identity and email address. No story text is sent for sign-in |
| Google Fonts | A request for the two typefaces |

The PC stores stories in `~/.local/share/parallax/desk.db` by default. The VPS preview uses a separate Docker volume. Stories and usage counts do not sync between the two installations.

## How it stays honest

- The AI chooses sentences by number. Every quote on the page is the stored sentence, and a number that does not exist is discarded.
- An answer keeps only statements with supporting sentences or comments. For a missing detail, Ask can run one web search and read up to three new pages. It quotes the pages it reads. Search snippets cannot support an answer. If the search fails or leaves a gap, the story answer stays visible with what is still missing.
- Opening a timeline item shows articles about it and how it relates to what you saved. That text must rest on stored sentences, and if they show no connection, the panel says so.
- When the articles only mention an item, one search looks for a report on it. Such a link is marked, because Parallax has not read that page and never quotes it.
- Quotes that only give the date, or come from an article about something else, are marked. The same marks follow a few seconds after an answer.
- AI requests that contain page text run with their tools disabled. If a tool is used anyway, the answer is discarded.
- A publisher's refusal is final. Parallax asks you to paste the text instead.
- A Monid route is used only while it is listed at zero, and a reported charge stops all later calls.

## Check it

```bash
cd desk && ./gradlew test
```

The tests make no outside requests. To check the page in a real browser, start an invented story and run the page check, which needs Playwright:

```bash
cd desk && ./gradlew demo -Pport=4799
```

```bash
cd desk && PLAYWRIGHT=/path/to/playwright-core CHROME=/path/to/chrome node check-page.mjs 4799
```

To measure real links, put them in a file outside Git, one on each line. The results contain other people's text, so keep them outside Git too:

```bash
desk/parallax probe ~/links.txt ~/new-results-folder
```
