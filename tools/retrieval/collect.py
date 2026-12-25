"""Bounded one-shot Monid collection. Keep run directories private."""
import argparse
import csv
import datetime as dt
import json
import os
from pathlib import Path
import time
import urllib.error
import urllib.request

TOPICS = Path(__file__).with_name("topics.csv")
ROUTES = {"news": ("tinyfish", "/free/search"),
          "reddit": ("sft", "/free/reddit/search"),
          "youtube": ("sft", "/free/youtube/search")}
FIELDS = {"news": "results", "reddit": "posts", "youtube": "videos"}
DAY = dt.timedelta(days=1)


def topics(path=TOPICS):
    with path.open(encoding="utf-8") as f:
        return list(csv.DictReader(f))


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def post(action, body, *, api_key=None):
    request = urllib.request.Request(
        "https://api.monid.ai/v1/" + action, json.dumps(body).encode(),
        {"Authorization": "Bearer " + (api_key or os.environ["MONID_API_KEY"]),
         "Content-Type": "application/json"})
    with urllib.request.build_opener(NoRedirect).open(request, timeout=45) as response:
        return json.loads(response.read(4 * 1024 * 1024))


def endpoint(route):
    provider, path = ROUTES[route]
    return {"provider": provider, "endpoint": path}


def inspect(route, **credentials):
    spec = post("inspect", endpoint(route), **credentials)
    price = {"type": "PER_CALL", "amount": {"value": 0, "currency": "USD"}}
    if (spec.get("price") != price or isinstance(spec["price"]["amount"]["value"], bool) or
            any(spec.get(k) != v for k, v in endpoint(route).items())):
        raise ValueError("Free route unavailable")
    return spec.get("offer", {}).get("limits")


def request(topic, route, page):
    if route == "news":
        params = dict(query=topic["query"], domain_type="news", page=page,
                      location=topic["country"], language=topic["language"],
                      after_date=str(dt.date.fromisoformat(topic["start"]) - DAY),
                      before_date=str(dt.date.fromisoformat(topic["end"]) + DAY))
        data = {"queryParams": params}
    else:
        body = dict(query=topic["query"], limit=10)
        if route == "reddit":
            body.update(sort="relevance", postedWithin="all-time")
        data = {"body": body}
    return dict(endpoint(route), input=data)


def parse(route, response):
    if response.get("cost") != {"value": 0, "currency": "USD"} or isinstance(response["cost"]["value"], bool):
        raise ValueError("Unknown or nonzero charge")
    status = (response.get("providerResponse") or {}).get("httpStatus")
    if status != 200 or response.get("status") != "COMPLETED":
        return {"status": "provider_error", "http": status, "usd": 0}
    items = response["output"][FIELDS[route]]
    if not isinstance(items, list):
        raise ValueError("Unexpected schema")
    hits = []
    for x in items[:10]:
        if not isinstance(x.get("url"), str) or (route != "news" and not x.get("id")):
            raise ValueError("Invalid result")
        fields = ("id", "url", "title", "postedAt", "text") if route != "news" else ("url", "date")
        hits.append({k: x.get(k) for k in fields})
    return dict(status="ok", http=status, usd=0, items=hits)


def save(path, result):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(result, ensure_ascii=False), encoding="utf-8")
    tmp.replace(path)


def collect(root, paired_android=False, trial_round=None):
    os.umask(0o077)
    root.mkdir(mode=0o700)
    cases = topics()
    if len(cases) != 10 or len({t["id"] for t in cases}) != 10:
        raise ValueError("Expected ten unique topics")
    if trial_round:
        cases = [t for t in cases if t["id"] in ("copom", "pix")]
        if len(cases) != 2:
            raise ValueError("Expected both trial topics")
    with (root / "topics.csv").open("w", encoding="utf-8", newline="") as out:
        writer = csv.DictWriter(out, fieldnames=list(cases[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(cases)
    limits = {route: inspect(route) for route in ROUTES}
    save(root / "limits.json", limits)
    blocked = set()
    for index, topic in enumerate(cases):
        schedule = [("news", 0), ("news", 1), ("reddit", 0), ("youtube", 0)]
        if paired_android:
            android_first = (index + (trial_round or 1)) % 2 == 1
            schedule.insert(0 if android_first else 2, ("chatgpt", 0))
        for route, page in schedule:
            if route == "chatgpt":
                from gateway import capture
                capture(root, topic)
                continue
            if route in blocked:
                continue
            path = root / f"{topic['id']}-{route}-{page}.json"
            row = dict(start=dt.datetime.now(dt.timezone.utc).isoformat(), status="pending")
            save(path, row)  # Reserve the attempt before dispatch. No implicit retries.
            start = time.monotonic()
            try:
                row.update(parse(route, post("run", request(topic, route, page))))
            except urllib.error.HTTPError as exc:
                row.update(status="http_error", http=exc.code)
            except (OSError, TimeoutError) as exc:
                row.update(status=type(exc).__name__)
            except (KeyError, TypeError, ValueError):
                row.update(status="invalid_response")
            row["seconds"] = round(time.monotonic() - start, 3)
            save(path, row)
            print(path.stem, row["status"], row.get("http"), row["seconds"], flush=True)
            if row.get("http") in (401, 402, 403) or "usd" not in row:
                raise SystemExit("Stopped on access failure or uncertain cost")
            if row.get("http") == 429:
                blocked.update(["reddit", "youtube"] if route != "news" else ["news"])


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("directory", type=Path)
    cli.add_argument("--run-free", required=True, action="store_true",
                     help="Up to 20 news and 20 social calls plus three inspections")
    cli.add_argument("--paired-android", action="store_true",
                     help="Also send 20 ChatGPT requests through a signed-in debug device")
    cli.add_argument("--trial-round", type=int, choices=[1, 2, 3],
                     help="Run just Copom and Pix, switching the first provider on round 2")
    args = cli.parse_args()
    collect(args.directory, args.paired_android, args.trial_round)
