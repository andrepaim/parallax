# How a story reaches the reader

The [web client](../web/desk.js) uses HTML, CSS and JavaScript without a bundler. It renders outside text as text nodes. The [asset server](../server/src/static.ts) serves an explicit file list. The [launcher](../parallax) runs the API and assets together locally. On a VPS, Traefik sends `/api/` to the Node server and everything else to an independent static container.

## From input to evidence

1. [Links](../server/src/links.ts) recognizes article and discussion URLs or plain text. [Mutations](../server/src/mutations.ts) commits a save, its initial job and any retry record together. An existing live link can resolve to its earlier story.
2. The [worker](../server/src/worker.ts) resumes due jobs and pending questions from SQLite. The [pipeline](../server/src/pipeline.ts) opens the seed, identifies the topic, finds coverage, reads pages and processes reporting and discussion. The reader can paste text if retrieval fails.
3. [Readers](../server/src/readers.ts) restrict destinations, handle provider results and extract sentences. [Analysis](../server/src/analysis.ts) checks structured model output against the supplied evidence. References identify a source and sentence or a discussion comment. A valid reference still needs human review for meaning.
4. [Projection](../server/src/view.ts) builds the browser response. [Events](../server/src/events.ts) announce changes so clients can refresh their view. Stopping the web container leaves the writer running.

Followed stories normally refresh every six hours for the first three days, daily thereafter and weekly after two weeks without news. Provider limits, retries and downtime can delay a check.

## Ask

The first AI pass works from the story. A lookup requires permission, a reported gap and a query that passes the filters in `publicQuery`. The worker publishes the interim answer, searches through Monid and considers up to three additional pages. Search and reading share a 40-second deadline. Model calls have separate timeouts.

The lookup uses a temporary copy of the source list. A supplement belongs to its question and cannot silently change the timeline. If a site or provider fails, the reader can still use the story evidence. Background story discovery is a separate operation and can use Codex web search.

## Persistence and isolation

[Store](../server/src/store.ts) owns one Linux record lock and one SQLite writer. The database stores story JSON, jobs, settings, provider usage and idempotency records. [Model](../server/src/model.ts) defines the persisted shape. Keep existing rows readable and test recovery with pending work before changing it.

[Codex](../server/src/codex.ts) serializes CLI turns and gives urgent work priority. Tasks and response schemas live in [tasks.json](../server/src/tasks.json). [Monid](../server/src/monid.ts) checks route pricing and records requests against rolling limits. In Settings, the default search limit is 200 per 24 hours. This controls Monid searches independently of AI plan limits.

[Hosted sign-in](../server/src/auth.ts) binds access to one verified Google owner. Sessions live in memory. See [privacy](privacy.md) for data flows and [operations](operations.md) for recovery.
