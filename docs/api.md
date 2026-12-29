# HTTP API v1

All paths below start with `/api/v1`. The [router](../server/src/server.ts) checks Host and Origin. Send one same-origin `Origin` header for POST, plus `Content-Type: application/json` and an object of up to 200,000 bytes. Use `{}` for an empty command. The hosted desk requires a Google session except for health and the login flow. Fetch `GET /api/v1/me` after signing in. Include its public `session` value in `X-Parallax-Session` on every hosted POST. Send it on GET too, or use `?session=…` on an event stream, to detect account changes in other tabs. The cookie authenticates the request. A missing required or mismatched session ID returns HTTP 409 with `session_changed`. Discard pending work and sign in again. Never replay a draft under another session.

## Read

| GET path | Result |
| --- | --- |
| `/health` | `{"ok":true}` while the HTTP listener responds |
| `/me` | Current desk ID and, in hosted mode, email, public session ID and expiry in Unix milliseconds |
| `/desk` | [Story rows and search availability](../tests/contracts/desk.json) |
| `/story/{id}` | [Story view](../tests/contracts/story.json) with evidence, updates and questions |
| `/settings` | [Limits, usage and login mode](../tests/contracts/settings.json) |
| `/status` | [Service status](../tests/contracts/status.json) including provider signals and overdue jobs |
| `/events` | Server-sent events with an initial empty message, story IDs on change and 20-second heartbeat comments |
| `/auth/google` and `/auth/google/callback` | Hosted browser redirects to start and complete sign-in |
| `/devices` | Hosted session IDs, creation and expiry times and the current session flag |

Refetch the desk or story after a change or reconnect. Times such as `savedAt` and `seenAt` use Unix milliseconds.

## Write

| POST path | Body fields and result |
| --- | --- |
| `/save` | `text` and optional `requestId`. Returns [saved IDs](../tests/contracts/save.json) |
| `/settings` | `searches` from 0 to 2000. Returns settings |
| `/story/{id}/ask` | `question` of 3–500 characters after normalization, optional boolean `allowWeb` and optional `requestId`. Returns [question IDs](../tests/contracts/ask.json) |
| `/story/{id}/again` | Numeric `question` ID and optional `allowWeb` |
| `/story/{id}/forget` | Numeric `question` ID |
| `/story/{id}/seen` | `at` in milliseconds |
| `/story/{id}/follow` | Boolean `on` |
| `/story/{id}/move` | Numeric `saying` and `position` IDs |
| `/story/{id}/text` | `text` and optional `source` ID for a failed or limited page |
| `/story/{id}/refresh`, `/story/{id}/delete`, `/story/{id}/restore` | Empty object. Delete returns `{}` |
| `/auth/logout`, `/devices/{id}/remove` | Empty object. Ends the current or another hosted session |

Story commands other than Ask and Delete return the updated view. Work can continue asynchronously. Up to three questions can be pending per story. Web access defaults to false in the API. The browser remembers the checkbox and sends permission explicitly.

Use a fresh UUID for each new save or question. Retry a lost response with the same UUID and inputs. Within seven days, reuse returns the original result or HTTP 409 for a conflicting request. [Errors](../tests/contracts/error.json) include `error` and `code`. Check for HTTP 401 before retrying an expired session.

## Try the local demo

With the [demo](development.md#demo) running, submit a question and read back the story after the worker answers.

```sh
base=http://127.0.0.1:4801
curl -fsS -H "Origin: $base" -H 'Content-Type: application/json' \
  -d '{"question":"What did contributors ask for?","allowWeb":false}' \
  "$base/api/v1/story/quarry/ask"
curl -fsS "$base/api/v1/story/quarry"
```
