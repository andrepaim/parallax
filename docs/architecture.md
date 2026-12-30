# How a story reaches the reader

The [web client](../web/desk.js) uses HTML, CSS and JavaScript without a bundler. It renders outside text as text nodes. The [asset server](../server/src/static.ts) serves an explicit file list. The [launcher](../parallax) runs the API and assets together locally. On a VPS, Traefik sends `/api/` to the Node server and everything else to an independent static container.

## From input to evidence

1. [Links](../server/src/links.ts) recognizes article and discussion URLs or plain text. [Mutations](../server/src/mutations.ts) commits a save, its initial job and any retry record together. An existing live link can resolve to its earlier story.
2. The [worker](../server/src/worker.ts) resumes due jobs and pending questions from SQLite. The [pipeline](../server/src/pipeline.ts) opens the seed, identifies the topic, finds coverage, reads pages and processes reporting and discussion. The reader can paste text if retrieval fails.
3. [Readers](../server/src/readers.ts) restrict destinations, handle provider results and extract sentences. [Analysis](../server/src/analysis.ts) checks structured model output against the supplied evidence. References identify a source and sentence or a discussion comment. A valid reference still needs human review for meaning.
4. [Projection](../server/src/view.ts) builds the browser response. [Events](../server/src/events.ts) announce changes so clients can refresh their view. Stopping the web container leaves the writer running.

Each batch of proposed events gets a second check against the original save and topic before it joins the timeline. Related background can appear there. The headline and summary change together only when both cite a direct development that passes the date check. If the review fails, the worker retries the batch. On the first refresh of an older story, Parallax also checks the existing headline. If it clearly describes another incident, the desk falls back to the original topic and hides the outdated recap until a supported update arrives.

Followed stories normally refresh every six hours for the first three days, daily thereafter and weekly after two weeks without news. Provider limits, retries and downtime can delay a check.

## Ask

The first AI pass works from the story. A lookup requires permission, a reported gap and a query that passes the filters in `publicQuery`. The worker publishes the interim answer, searches through Monid and considers up to three additional pages. Search and reading share a 40-second deadline. Model calls have separate timeouts.

The lookup uses a temporary copy of the source list. A supplement belongs to its question and cannot silently change the timeline. If a site or provider fails, the reader can still use the story evidence. Background story discovery is a separate operation and can use Codex web search.

## Persistence and isolation

[Store](../server/src/store.ts) owns one Linux record lock and one SQLite writer. The database stores story JSON, jobs, settings, provider usage and idempotency records. [Model](../server/src/model.ts) defines the persisted shape. Keep existing rows readable and test recovery with pending work before changing it.

[Codex](../server/src/codex.ts) serializes CLI turns and gives urgent work priority. Tasks and response schemas live in [tasks.json](../server/src/tasks.json). [Monid](../server/src/monid.ts) checks route pricing and records requests against rolling limits. In Settings, the default search limit is 200 per 24 hours. This controls Monid searches independently of AI plan limits.

[Hosted sign-in](../server/src/auth.ts) checks a verified Gmail address against the enabled accounts in SQLite and binds the Google subject on first login. Sessions and per-user event streams live in memory. The API derives ownership from the session. Each desk receives a UserStore with a fixed user ID. Both short read transactions and writes filter on that ID. Links, settings and retry keys are unique per user. Story IDs remain globally unique, and each job derives its ownership from its story.

The single worker rotates between enabled desks when allocating its four story and two question slots. A shared Codex queue and Monid account coordinate provider throttling. The scoped ledger charges each call to its initiating desk. Each desk starts with its own search limit of 200 per 24 hours. Server-side diagnostics and backup checks have separate administrative access. See [privacy](privacy.md) for data flows and [operations](operations.md) for recovery.
