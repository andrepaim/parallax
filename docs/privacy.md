# Privacy and retention

Parallax is a single-owner application. Anyone who can reach an unauthenticated local listener can read and modify its desk. Keep local mode on loopback. Use the [hosted configuration](deployment.md) for other devices.

## What leaves the machine

| Recipient | What it can receive |
| --- | --- |
| OpenAI through Codex | Story text, source passages, comments, questions, previous answers and instructions needed for analysis. Story discovery can use live web search. |
| Monid and its retrieval providers | Search terms, page URLs and social post or thread identifiers. Ask may submit a filtered query about a missing detail. |
| Publishers and discussion services | Requests for pages and public discussions, including the server’s network address. |
| Google | Hosted sign-in requests and account verification. Browsers also request fonts from Google Fonts. |
| Your VPS and proxy | Browser requests, including links or text sent through the installed share target. |

Disabling *Search the web if needed* limits retrieval for that question. It still uses AI. Query filters can miss private information. Avoid saving secrets, confidential documents or sensitive personal details. Provider retention is outside the desk’s control.

## What stays on disk

* The SQLite file holds story text, links, excerpts, discussions, questions, answers, settings, usage and queued work. Local defaults are `~/.local/share/parallax/desk.db` and `~/.config/parallax/`. XDG data and configuration roots override these paths.
* Delete hides a story immediately. Startup purges stories deleted more than seven days ago and old usage and retry records. Removing a question changes the live story. Existing snapshots keep their earlier contents. Neither operation guarantees secure erasure.
* Keep configuration, the Codex login, database, logs and backups private. The application does not encrypt SQLite files or automatically prune snapshots. See [operations](operations.md).
* A shared link or text arrives in a GET query before the client clears it from the address bar. A draft can survive a login redirect in session storage. The browser stores reading preferences locally. Check upstream proxy logging separately.

## Hosted access

The server verifies a personal Gmail owner. The secure, HTTP-only session cookie expires after 12 hours. Sessions also end on server restart. Settings can sign out other devices. Use a dedicated host and review changes to server images, workflows, release pins and installed deployment scripts before granting access to live data.
