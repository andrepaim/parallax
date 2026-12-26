# Parallax desk

A web app that runs on your PC. Paste a link to a post or an article and carry on reading. Parallax builds a timeline of the story, shows the distinct points of view in their own words, and keeps both up to date.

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

## What leaves the PC

| To | What |
| --- | --- |
| Monid, free routes only | Search phrases, links to X and Reddit posts, and links of pages that need a remote browser |
| Codex | Text, titles and dates of the pages, comments and pasted text it compares, and the questions you ask. Web search receives only the topic and its search phrases |
| Publishers and X | Requests for their public pages and posts |
| Algolia, which runs Hacker News search | Search words and thread numbers |
| Google Fonts | A request for the two typefaces |

By default, stories are stored in `~/.local/share/parallax/desk.db`, which only your account can read.

## How it stays honest

- The AI chooses sentences by number. Every quote on the page is the stored sentence, and a number that does not exist is discarded.
- An answer to your question keeps only the statements that point to a stored sentence or comment. If the sources do not say, the answer says so.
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
