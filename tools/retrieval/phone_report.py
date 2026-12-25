"""Check Parallax Lab exports offline. Print counts only, never URLs or credentials."""
import argparse
from datetime import datetime, timedelta
from itertools import combinations
import json
from pathlib import Path

from collect import topics
from retrieve import merge


def identity(url):
    return url.removeprefix("https://").removeprefix("www.")


def check(report):
    if report["format"] != "parallax-lab-1" or report["planned"] not in (2, 10):
        raise ValueError("Unknown report")
    if report["round"] not in (1, 2, 3) or not report["model"]:
        raise ValueError("Missing round or model")
    expected = topics()
    if report["planned"] == 2:
        expected = [t for t in expected if t["id"] in ("copom", "pix")]
    if not 0 < len(report["results"]) <= len(expected):
        raise ValueError("Inconsistent topic count")
    output = {}
    for i, item in enumerate(report["results"]):
        if item["topic"] != expected[i] or item["chatFirst"] != (i % 2 == 0):
            raise ValueError("Topic or merge order mismatch")
        pages = item["pages"]
        order = ["chatgpt", "news"]
        if (i + report["round"]) % 2 == 0:
            order.reverse()
        if [(p["provider"], p["page"]) for p in pages] != [(name, n) for name in order for n in (0, 1)]:
            raise ValueError("Missing or out-of-order page")
        times = [datetime.fromisoformat(p["start"]) for p in pages]
        if max(times) - min(times) > timedelta(hours=1):
            raise ValueError("Unpaired searches")
        lanes = {}
        for label, provider in [("A", "chatgpt"), ("B", "news")]:
            lanes[label] = list(dict.fromkeys(identity(url) for p in pages
                                              if p["provider"] == provider for url in p["urls"]))[:20]
        a, b = lanes["A"], lanes["B"]
        lanes["D"] = merge(a, b) if i % 2 == 0 else merge(b, a)
        if lanes["D"] != list(map(identity, item["merged"])):
            raise ValueError("Merge mismatch")
        access = item["access"]
        if access and (set(access) != set(a + b) or
                       set(access.values()) - {"readable", "restricted", "unreadable"}):
            raise ValueError("Incomplete article checks")
        for cutoff in (5, 10, 20):
            ids = {name: set(urls[:cutoff]) for name, urls in lanes.items()}
            readable = {k for k, v in access.items() if v == "readable"}
            line = []
            for name, urls in ids.items():
                count = len(urls & readable) if access else "?"
                line.append(f"{name} {count}/{len(urls)}")
                if access and name != "D":
                    gained = len((ids["D"] - urls) & readable)
                    lost = len((urls - ids["D"]) & readable)
                    line.append(f"(D +{gained}/-{lost})")
            output[expected[i]["id"], cutoff] = (ids, " ".join(line))
    return output


def main(paths):
    reports = [json.loads(path.read_text(encoding="utf-8")) for path in paths]
    if len({(r["model"], r["planned"]) for r in reports}) != 1:
        raise ValueError("Different model or scope")
    rounds = {}
    for report in reports:
        n = report["round"]
        if n in rounds:
            raise ValueError("Duplicate round")
        rows = check(report)
        rounds[n] = rows
        print(f"Round {n}, {len(report['results'])}/{report['planned']} complete, readable/returned")
        for (case, cutoff), (_, line) in rows.items():
            print(case, cutoff, line)
    for a, b in combinations(rounds, 2):
        for case in sorted(rounds[a].keys() & rounds[b].keys()):
            for lane in "ABD":
                x, y = rounds[a][case][0][lane], rounds[b][case][0][lane]
                j = round(len(x & y) / len(x | y), 3) if x or y else "undefined"
                print("URL overlap", a, b, *case, lane, j)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reports", nargs="+", type=Path)
    main(parser.parse_args().reports)
