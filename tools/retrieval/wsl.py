"""Desktop Copom and Pix experiment. Fresh Codex searches are a separate diagnostic."""
import argparse
from html import escape
from tempfile import TemporaryDirectory
from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import time
from urllib.parse import urlsplit, parse_qsl

import bcb
import collect
import curate
import phone_report
from retrieve import uid

KEY_FILE = Path.home() / ".config/parallax/retrieval.env"
CASES = {t["id"]: t for t in collect.topics() if t["id"] in ("copom", "pix")}


def read_key(path):
    # This is data, never shell code. Keep the credential out of subprocesses.
    with os.fdopen(os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)) as f:
        info = os.fstat(f.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
            raise ValueError("Use an owner-only key file (chmod 600)")
        line = f.read(4097).strip()
    match = re.fullmatch(r'MONID_API_KEY=[ \t]*([\x27"]?)([A-Za-z0-9._~+/=-]{1,4096})\1', line)
    if not match:
        raise ValueError("Expected one MONID_API_KEY entry")
    return match[2]


def valid_url(url):
    try:
        return isinstance(url, str) and bool(valid_https(url))
    except ValueError:
        return False


def valid_https(url):
    u = urlsplit(url)
    private = {"key", "token", "api_key", "auth", "password", "signature", "access_token"}
    return (len(url) <= 4096 and u.scheme == "https" and u.hostname and u.username is None
            and u.port in (None, 443) and not re.search(r'[\x00-\x20<>"\\]', url)
            and not any(k.lower() in private for k, _ in parse_qsl(u.query)))


def validate_codex(pages, now):
    if set(pages) != set(CASES):
        raise ValueError("Expected Copom and Pix")
    for case, batch in pages.items():
        if len(batch) != 2:
            raise ValueError("Expected two Codex searches per topic")
        for page in batch:
            age = now - datetime.fromisoformat(page["start"])
            if not timedelta(0) <= age < timedelta(hours=1):
                raise ValueError("Codex search outside pairing window")
            if not page["query"].startswith(CASES[case]["query"]):
                raise ValueError("Wrong topic query")
            if not 1 <= len(page["urls"]) <= 20 or not all(map(valid_url, page["urls"])):
                raise ValueError("Invalid Codex URL list")


def capture(directory, codex, key_file):
    pages = json.loads(codex.read_text())
    validate_codex(pages, datetime.now(timezone.utc))
    key = read_key(key_file)
    directory.mkdir(mode=0o700)  # Never overwrite a prior attempt.
    collect.save(directory / "codex.json", pages)
    try:
        collect.inspect("news", api_key=key)
        print("TinyFish free price confirmed", flush=True)
        for case, topic in CASES.items():
            for n in range(2):
                path = directory / f"{case}-news-{n}.json"
                now = datetime.now(timezone.utc)
                validate_codex(pages, now)
                entry = dict(start=now.isoformat(), status="pending")
                collect.save(path, entry)
                start = time.monotonic()
                result = collect.parse("news", collect.post(
                    "run", collect.request(topic, "news", n), api_key=key))
                if result["status"] != "ok":
                    raise ValueError("Invalid news response")
                for item in result["items"]:
                    if not valid_url(item["url"]):
                        item.clear()
                        item.update(url=None, rejected=True)
                entry.update(result, seconds=round(time.monotonic()-start, 3))
                collect.save(path, entry)
                print(case, n, len(entry["items"]), "links, USD 0", flush=True)
    except Exception:
        raise SystemExit("Monid capture stopped. Check access, price and usage before retrying.") from None


def local_trial(directory):
    codex = json.loads((directory / "codex.json").read_text())
    for case in CASES:
        pages = []
        for n in range(2):
            data = json.loads((directory / f"{case}-news-{n}.json").read_text())
            if data["status"] != "ok" or data["usd"] != 0:
                raise ValueError("Incomplete TinyFish pair")
            validate_codex(codex, datetime.fromisoformat(data["start"]))
            pages.append([item["url"] for item in data["items"]])
        yield "codex", case, [p["urls"] for p in codex[case]], pages


def saved_trials(paths):
    seen = set()
    for report in phone_report.with_pix_retries([json.loads(p.read_text()) for p in paths]):
        phone_report.check(report)
        if report["planned"] != 2 or report["round"] in seen:
            raise ValueError("Expected distinct two-topic trial rounds")
        seen.add(report["round"])
        for item in report["results"]:
            left, right = [[p["urls"] for p in item["pages"] if p["provider"] == provider]
                           for provider in ("chatgpt", "news")]
            yield f"saved-{report['round']}", item["topic"]["id"], left, right


def candidates(left, right):
    # Use original distinct ranks and retain every page position. Never mix rounds.
    pool = {}
    for lane, pages in (("A", left), ("B", right)):
        ranks = {}
        for page, urls in enumerate(pages):
            for pos, url in enumerate(urls, 1):
                if valid_url(url):
                    key = uid(url)
                else:
                    # Keep a placeholder in the baseline. Never store or fetch the URL.
                    key, url = f"rejected-{lane}-{page}-{pos}", None
                rank = ranks.setdefault(key, len(ranks)+1)
                if rank <= 20:
                    row = pool.setdefault(key, dict(id=key, url=url, positions=[]))
                    row[lane] = rank
                    row["positions"].append([lane, page, pos])
    return list(pool.values())


def fetch_articles(folder, trials):
    folder.mkdir(mode=0o700, exist_ok=True)
    urls = {r["id"]: r["url"] for _, _, a, b in trials for r in candidates(a, b) if r["url"]}
    pending = [json.dumps(dict(id=k, url=v)) for k, v in urls.items()
               if not (folder / (k+".json")).exists()]
    print(f"WSL reader: {len(urls)} URLs, {len(pending)} new", flush=True)
    if pending:
        env = {k: v for k, v in os.environ.items() if k != "MONID_API_KEY"}
        subprocess.run([Path(__file__).resolve().with_name("reader.sh"), folder.resolve()],
                       input="\n".join(pending), text=True, check=True, env=env)


def render(reports):
    parts = ["""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Parallax · Retrieval review</title>
<style>body{margin:3em auto;padding:0 1em;max-width:55em;color:#152e3b;background:#fbf9f2;
font:17px/1.55 system-ui}h1,h2{font-family:Georgia,serif}h2{border-top:2px solid;padding-top:1em}
a{color:#046454}small{display:block;color:#475664}li{margin-bottom:.7em}
aside{background:#e2ede8;padding:1em}td,th{text-align:left;padding:.3em .8em .3em 0}
table{width:100%;font-size:.9em}summary{cursor:pointer}</style>
<h1>Parallax · Retrieval review</h1>
<p>Each list uses one pair of searches per provider. Codex links were selected from web results.
Saved trials use earlier ChatGPT citations. All pages were checked from WSL.</p>
<p>Matches are dated reports that pass topic rules, counting overlapping text once.
The rules cannot establish independent reporting. Unfilled slots stay empty.</p>"""]
    for report in reports:
        name = report["trial"]
        index = {r["id"]: r for r in report["rows"]}
        parts.append(f'<h2>{report["topic"].title()} · {escape(name)}</h2>')
        parts.append("<table><tr><th>First 10</th><th>Shown</th><th>Read</th><th>Matches</th><th>Events</th><th>Verified</th></tr>")
        names = {"A": "Codex" if name == "codex" else "ChatGPT", "B": "TinyFish",
                 "D": "Alternating", "D readable": "Readable from first 20"}
        for lane, score in report["scores"]["10"].items():
            parts.append(f'<tr><td>{names.get(lane, lane)}</td><td>{score["shown"]}</td>'
                         f'<td>{score["readable"]}</td><td>{score["stories"]}</td>'
                         f'<td>{len(score["events"])}</td><td>{len(score["records"])}</td></tr>')
        parts.append("</table><h3>Banco Central · official records</h3><aside>")
        for doc in report["documents"]:
            label = escape(doc["record"])
            if doc["ids"]:
                href = escape(index[doc["ids"][0]]["url"])
                label = f'<a rel="noreferrer" href="{href}">{label}</a>'
            parts.append(f'{label} · {escape(doc["status"])}<br>')
        parts.append("</aside><h3>Ranked reporting</h3><ol>")
        for key in report["ranked"]:
            r = index[key]
            parts.append(f'<li><a rel="noreferrer" href="{escape(r["url"])}">{escape(r["title"])}</a>'
                         f'<small>{escape(r["publisher"])} · {r["date"]} ({r["date_source"]})'
                         f' · Event {r["event"]} · {names["A"]} {r.get("A", "–")} · TinyFish {r.get("B", "–")}'
                         f' · Alternating {r.get("D", "–")}</small></li>')
        parts.append("</ol><details><summary>Review exclusions</summary><ul>")
        for r in report["rows"]:
            if "rank" not in r and "record" not in r:
                label = r.get("title") or (urlsplit(r["url"]).hostname if r["url"] else "Rejected URL")
                parts.append(f'<li>{escape(label)} · {escape(r["reason"])}</li>')
        parts.append("</ul></details>")
    return "\n".join(parts) + "</html>"


def rank(directory, trials, cache, keep=False):
    if not trials:
        raise ValueError("Supply --live or --saved")
    directory.mkdir(mode=0o700, exist_ok=True)
    info = directory.stat()
    if info.st_uid != os.getuid() or info.st_mode & 0o077:
        raise ValueError("Use an owner-only output directory")
    reports = []
    with TemporaryDirectory(dir=directory) as tmp:
        folder = cache or (directory / "articles" if keep else Path(tmp))
        if keep and folder.exists():
            raise ValueError("Refusing to reuse an existing cache")
        if not cache:
            fetch_articles(folder, trials)
        articles = {}
        for tag, case, left, right in trials:
            rows = candidates(left, right)
            for row in rows:
                key = row["id"]
                if row["url"] and key not in articles:
                    articles[key] = json.loads((folder / (key+".json")).read_text())
            docs = bcb.documents(case, rows, folder, offline=bool(cache))
            result = curate.rank(CASES[case], rows, articles, docs)
            reports.append(dict(trial=tag, **result))
            print(tag, case, "first ten matches", {k: v["stories"] for k, v in result["scores"]["10"].items()})
    collect.save(directory / "report.json", reports)
    (directory / "index.html").write_text(render(reports), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    live = sub.add_parser("capture", help="One price inspection and four free news calls")
    live.add_argument("directory", type=Path)
    live.add_argument("--codex", required=True, type=Path)
    live.add_argument("--key-file", type=Path, default=KEY_FILE)
    live.add_argument("--run-free", required=True, action="store_true")
    replay = sub.add_parser("rank", help="Read and rank without calling search providers")
    replay.add_argument("directory", type=Path)
    replay.add_argument("--live", type=Path)
    replay.add_argument("--saved", type=Path, nargs="+", default=[])
    modes = replay.add_mutually_exclusive_group()
    modes.add_argument("--keep-cache", action="store_true", help="Retain private article bodies for review")
    modes.add_argument("--offline-cache", type=Path, help="Require existing reader and document outcomes")
    args = parser.parse_args()
    os.umask(0o077)
    if args.action == "capture":
        capture(args.directory, args.codex, args.key_file)
    else:
        trials = list(local_trial(args.live)) if args.live else []
        rank(args.directory, trials + list(saved_trials(args.saved)), args.offline_cache, args.keep_cache)


if __name__ == "__main__":
    main()
