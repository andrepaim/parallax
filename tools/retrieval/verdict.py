"""Summarize coverage independently from approval, cost and latency."""
import argparse
import csv
from pathlib import Path
from collect import topics


def load(directory, name):
    with (directory / name).open(encoding="utf-8") as f:
        return list(csv.DictReader(f))


def verdict(rows, cases):
    if (len(cases) != 10 or len(rows) != 10 or {r["topic"] for r in rows} != cases or
            any(r["coverage_pass"] == "" or r["state"] != "ok" for r in rows)):
        return "incomplete"
    passed = [r for r in rows if int(r["coverage_pass"])]
    comparable = sum(int(r["comparable"]) > 0 for r in passed)
    outcome = "meets coverage" if len(passed) >= 7 and comparable >= 4 else "below threshold"
    return f"{len(passed)}/10 covered, {comparable}/10 comparable, {outcome}"


def summarize(directory):
    cases = {t["id"] for t in topics(directory / "topics.csv")}
    scores = load(directory, "scores.csv") if (directory / "scores.csv").exists() else []
    for lane in ["A", "B", "D"]:
        rows = [r for r in scores if r["lane"] == lane and r["cutoff"] == "20"]
        print(lane, verdict(rows, cases) if rows else "no scored rows")
    social = load(directory, "social.csv")
    for depth in ["5", "10"]:
        rows = [r for r in social if r["cutoff"] == depth and r["state"] == "ok"]
        leads = {(r["topic"], lead) for r in rows for lead in r["leads"].split("|") if lead}
        print("C", depth, len(rows), "successful lists,", len(leads), "candidate leads on",
              len({case for case, _ in leads}), "topics")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    summarize(parser.parse_args().directory)
