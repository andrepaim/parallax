"""Generate a review sheet, then compute the RFC cutoffs from reviewed items."""
import argparse
import datetime as dt
import csv
from collections import defaultdict
import json
from pathlib import Path
import re

from collect import topics
from retrieve import pages, rankings, social_id, uid

REVIEW = "topic id event origin report primary lead reason".split()


def write(path, rows, columns=None):
    with path.open("w", newline="", encoding="utf-8") as f:
        out = csv.DictWriter(f, fieldnames=columns or list(rows[0]), lineterminator="\n")
        out.writeheader()
        out.writerows(rows)


def read_reviews(path):
    result = {}
    if path.exists():
        with path.open(encoding="utf-8") as f:
            for item in csv.DictReader(f):
                key = item["topic"], item["id"]
                if key in result or (item["origin"] and not item["event"]) or (item["report"] and not item["origin"]):
                    raise ValueError(f"Invalid review {key}")
                if not any(item[k] for k in ("event", "origin", "primary", "lead", "reason")):
                    continue
                if not item["reason"]:
                    raise ValueError(f"Missing rationale {key}")
                result[key] = item
    return result


def coverage(rows, kind):
    # Default to one report per origin. Distinct reporting can still depend on
    # one interview. A reprint shares both the report and the origin.
    groups = defaultdict(dict)
    sources = defaultdict(set)
    for row in rows:
        if row.get("origin"):
            if row["status"] != "readable":
                raise ValueError("Cannot count unreadable reporting")
            event, origin = row["event"], row["origin"]
            groups[event].setdefault(row.get("report") or origin, row["publisher"])
            sources[event].add(origin)
    comparable = [e for e, origins in groups.items()
                  if len(sources[e]) >= 2 and len(set(origins.values())) >= 3]
    emerging = [e for e in groups if len(sources[e]) >= 2 and e not in comparable]
    passed = bool(groups) if kind == "focused" else len(groups) >= 3 and bool(comparable or emerging)
    return dict(events=len(groups), comparable=len(comparable), emerging=len(emerging),
                single=len(groups)-len(comparable)-len(emerging),
                reports=sum(map(len, groups.values())), origins=sum(map(len, sources.values())),
                publishers=len({v for g in groups.values() for v in g.values()}),
                event_ids="|".join(sorted(groups)), coverage_pass=int(passed))


def timing(records):
    ok = [r for r in records if r["status"] == "ok"]
    state = "ok" if len(ok) == len(records) else ("partial" if ok else records[0]["status"])
    return dict(state=state, attempts=sum(r["status"] != "unavailable" for r in records),
                api_s=round(sum(r.get("seconds", 0) for r in records), 3),
                usd=sum(r["usd"] for r in records) if all("usd" in r for r in records) else "")


def compare(entries):
    """Compute both sides of every paired merge, preserving primary record ranks."""
    comparisons = []
    for case in sorted({r["topic"] for r in entries if r["lane"] == "D"}):
        for cutoff in (5, 10, 20):
            for measure in ("event", "primary"):
                ranks = {lane: {} for lane in ("A", "B", "D")}
                for r in entries:
                    if r["topic"] != case or not r[measure] or (measure == "event" and not r["origin"]):
                        continue
                    ranks[r["lane"]].setdefault(r[measure], r["rank"])
                for lane in ("A", "B"):
                    before, after = [{k for k, v in ranks[x].items() if v <= cutoff} for x in (lane, "D")]
                    comparisons.append(dict(topic=case, baseline=lane, cutoff=cutoff, measure=measure,
                                            retained="|".join(sorted(before & after)),
                                            gained="|".join(sorted(after - before)),
                                            lost="|".join(sorted(before - after)),
                                            safeguard_loss=int(measure == "primary" and cutoff >= 10 and bool(before - after))))
    return comparisons


def utc_date(stamp):
    try:
        instant = dt.datetime.fromisoformat(stamp)
        return str(instant.astimezone(dt.timezone.utc).date()) if instant.tzinfo else ""
    except (TypeError, ValueError):
        return ""


def score(root):
    review = read_reviews(root / "review.csv")
    entries, scores, social, template, calls = [], [], [], {}, []
    for index, topic in enumerate(topics(root / "topics.csv")):
        case = topic["id"]
        for route in ("news", "reddit", "youtube", "chatgpt"):
            for page, metadata in enumerate(pages(root, case, route)):
                if metadata["status"] != "unavailable":
                    calls.append(dict(topic=case, route=route, page=page, returned=len(metadata.get("items", [])),
                                      **{k: metadata.get(k, "") for k in
                                         ("start", "status", "http", "seconds", "usd", "model")}))
        urls = {}
        lanes = rankings(root, case, index, urls)
        articles = {}
        for key in urls:
            article = json.loads((root / "articles" / (key + ".json")).read_text())
            if uid(article["url"]) != key:
                raise ValueError("Article ID mismatch")
            if article["status"] == "readable":
                template[case, key] = dict(topic=case, id=key)
            articles[key] = article
        for lane, ids in lanes.items():
            a = list(pages(root, case, "chatgpt"))
            b = list(pages(root, case, "news"))
            metrics = timing({"A": a, "B": b, "D": a + b}[lane])
            if lane == "D":
                metrics["api_s"] = max(timing(a)["api_s"], timing(b)["api_s"])
            rows = []
            for rank, key in enumerate(ids, 1):
                article = articles[key]
                label = review.get((case, key), {})
                if label.get("primary") and (article["status"] != "readable" or
                                              label["primary"] not in topic["critical"].split("|")):
                    raise ValueError("Critical record does not match the topic")
                row = dict(topic=case, lane=lane, rank=rank, id=key,
                           publisher=article.get("publisher", ""), status=article["status"],
                           seconds=round(article["seconds"], 3),
                           **{k: label.get(k, "") for k in ["event", "origin", "report", "primary"]})
                rows.append(row)
                entries.append(row)
            for cutoff in [5, 10, 20]:
                sub = rows[:cutoff]
                elapsed = metrics["api_s"]
                first = ""
                for row in sub:
                    elapsed += row["seconds"]
                    if row["origin"] and first == "":
                        first = round(elapsed, 3)
                stats = coverage(sub, topic["kind"])
                if metrics["state"] != "ok" or any(
                    row["status"] == "readable" and (case, row["id"]) not in review for row in sub
                ):
                    stats["coverage_pass"] = ""
                scores.append(dict(topic=case, language=topic["language"], lane=lane,
                                   cutoff=cutoff, returned=len(sub),
                                   readable=sum(r["status"] == "readable" for r in sub),
                                   tracked=sum(bool(r["event"]) for r in sub),
                                   primary=len({r["primary"] for r in sub if r["primary"]}),
                                   **stats, **metrics, serial_s=round(elapsed, 3), first_serial_s=first,
                                   serial_s_per_event=round(elapsed/stats["events"], 3) if stats["events"] else "",
                                   usd_per_event=metrics["usd"]/stats["events"]
                                   if stats["events"] and metrics["usd"] != "" else ""))
        for route in ["reddit", "youtube"]:
            record = next(pages(root, case, route))
            rows = record.get("items", [])
            for limit in (5, 10):
                seen, bodies, leads = set(), set(), set()
                missing = within = repeats = 0
                for row in rows[:limit]:
                    key = social_id(route, row["id"])
                    date = utc_date(row.get("postedAt"))
                    missing += int(not date)
                    if not topic["start"] <= date <= topic["end"]:
                        continue
                    within += 1
                    text = re.sub(r"\s+", " ", (row.get("text") or "").strip()).casefold()
                    if key in seen or (text and text in bodies):
                        repeats += 1
                        continue
                    seen.add(key)
                    bodies.add(text)
                    template[case, key] = dict(topic=case, id=key)
                    lead = review.get((case, key), {}).get("lead")
                    if lead:
                        leads.add(lead)
                social.append(dict(topic=case, route=route, cutoff=limit, returned=len(rows[:limit]),
                                   in_window=within, missing_date=missing, repeated=repeats,
                                   leads="|".join(sorted(leads)), **timing([record])))
    if set(review) - set(template):
        raise ValueError("Stale or ineligible review IDs")
    write(root / "template.csv", list(template.values()), REVIEW)
    write(root / "social.csv", social)
    for name, data in [("calls", calls), ("scores", scores), ("news", entries), ("comparison", compare(entries))]:
        path = root / (name + ".csv")
        if data:
            write(path, data)
        else:
            path.unlink(missing_ok=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    score(parser.parse_args().directory)
