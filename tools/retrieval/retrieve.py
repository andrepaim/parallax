"""Normalize citations and provider results, then run the JVM extractor once per URL."""
import argparse
import datetime as dt
import hashlib
from itertools import zip_longest
import json
import os
from pathlib import Path
import subprocess
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

from collect import topics

TRACKING = {"fbclid", "gclid", "dclid", "msclkid", "mc_cid", "mc_eid", "igshid", "_ga", "_gl"}


def canonical(url):
    try:
        p = urlsplit(url)
        if p.scheme not in ("http", "https") or p.username is not None or p.port not in (None, 443):
            return url
        host = p.hostname.lower().removeprefix("www.")
        query = [(k, v) for k, v in parse_qsl(p.query, keep_blank_values=True)
                 if not k.lower().startswith("utm_") and k.lower() not in TRACKING]
        return urlunsplit(("https", host, p.path or "/", urlencode(query), ""))
    except (AttributeError, ValueError):
        return url


def uid(url):
    return hashlib.sha256(canonical(url).encode()).hexdigest()[:16]


def social_id(route, native_id):
    return route + "-" + hashlib.sha256(str(native_id).encode()).hexdigest()[:16]


def merge(first, second):
    return list(dict.fromkeys(x for pair in zip_longest(first, second)
                              for x in pair if x is not None))[:20]


def citations(record, topic):
    """Import an authorized WebAnswer export, never scan model prose for links."""
    if record["status"] != "ok":
        return record
    if (record.get("topic") != topic or not record.get("model") or
            not dt.datetime.fromisoformat(record["start"]).tzinfo or
            not 0 <= record["seconds"] or not 1 <= len(record["webLinks"]) <= 32):
        raise ValueError("Mismatched gateway export")
    links = sorted(record["webLinks"], key=lambda x: x["start"])
    return dict(record, items=[{"url": x["url"]} for x in links])


def pages(root, case, route):
    for n in range(2 if route in ("news", "chatgpt") else 1):
        path = root / f"{case}-{route}-{n}.json"
        record = json.loads(path.read_text()) if path.exists() else {"status": "unavailable"}
        if route == "chatgpt" and path.exists():
            topic = next(t for t in topics(root / "topics.csv") if t["id"] == case)
            record = citations(record, topic)
        yield record


def rankings(root, case, index, urls):
    lanes = {}
    pair = []
    for route, lane in [("chatgpt", "A"), ("news", "B")]:
        records = list(pages(root, case, route))
        pair.extend(records)
        if lane == "A" and len({r.get("model") for r in records if r["status"] == "ok"}) > 1:
            raise ValueError("Model changed between searches")
        if not any(r["status"] == "ok" for r in records):
            continue
        ids = []
        for record in records:
            if record["status"] != "ok":
                continue
            for item in record["items"]:
                url = item["url"]
                key = uid(url)
                if key not in ids and len(ids) < 20:
                    urls.setdefault(key, url)
                    ids.append(key)
        lanes[lane] = ids
    if all(r["status"] == "ok" for r in pair):
        starts = [dt.datetime.fromisoformat(r["start"]) for r in pair]
        if max(starts) - min(starts) > dt.timedelta(hours=1):
            return lanes
        a, b = lanes["A"], lanes["B"]
        lanes["D"] = merge(b, a) if index % 2 else merge(a, b)
    return lanes


def retrieve(root):
    os.umask(0o077)
    target = root.resolve() / "articles"
    target.mkdir(exist_ok=True, mode=0o700)
    urls = {}
    for i, t in enumerate(topics(root / "topics.csv")):
        rankings(root, t["id"], i, urls)
    pending = [json.dumps(dict(id=k, url=v)) for k, v in urls.items()
               if not (target / (k + ".json")).exists()]
    print(f"{len(urls)} distinct URLs, {len(pending)} pending", flush=True)
    if pending:
        subprocess.run([Path(__file__).with_name("reader.sh").resolve(), target],
                       input="\n".join(pending), text=True, check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    retrieve(parser.parse_args().directory)
