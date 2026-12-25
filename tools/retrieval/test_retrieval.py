import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import collect
import retrieve
from score import compare, coverage, score, utc_date, write, REVIEW
from verdict import verdict, load

TOPIC = collect.topics()[0]
NOW = "2026-12-25T00:00:00+00:00"
URL = "https://example.com/news"


def article(origin, publisher, report="", event="vote"):
    return dict(status="readable", event=event, origin=origin, report=report, publisher=publisher)


class RetrievalTest(unittest.TestCase):
    def test_request(self):
        req = collect.request(TOPIC, "news", 1)
        self.assertEqual(req["endpoint"], "/free/search")
        q = req["input"]["queryParams"]
        self.assertEqual((q["after_date"], q["before_date"], q["page"]),
                         ("2026-12-08", "2026-12-25", 1))
        self.assertEqual(collect.request(TOPIC, "reddit", 0)["input"]["body"]["limit"], 10)

    def test_no_paid_calls(self):
        spec = dict(collect.endpoint("news"), price={"type": "PER_CALL", "amount": {"value": 1, "currency": "USD"}})
        with TemporaryDirectory() as tmp, patch("collect.post", return_value=spec) as post:
            with self.assertRaises(ValueError):
                collect.collect(Path(tmp) / "run")
            self.assertEqual(post.call_count, 1)
            self.assertEqual(post.call_args.args[0], "inspect")

    def test_transport_success_is_not_provider_success(self):
        resp = dict(status="COMPLETED", providerResponse={"httpStatus": 429})
        with self.assertRaises(ValueError):
            collect.parse("news", resp)
        resp["cost"] = {"value": 0, "currency": "USD"}
        self.assertEqual(collect.parse("news", resp)["status"], "provider_error")
        resp["providerResponse"]["httpStatus"] = 200
        resp["output"] = {"results": [{"title": "no url"}]}
        with self.assertRaises(ValueError):
            collect.parse("news", resp)

    def test_canonical_and_turns(self):
        self.assertEqual(retrieve.uid(URL), retrieve.uid("https://www.example.com/news?utm_source=x#intro"))
        self.assertNotEqual(retrieve.uid(URL), retrieve.uid(URL + "?id=3"))
        self.assertEqual(retrieve.merge(["a", "b", "c"], ["b", "d", "e"]), list("abdce"))
        self.assertEqual(len(retrieve.merge(range(25), [])), 20)

    def test_origin_and_copy(self):
        rows = [article("wire", "p1"), article("wire", "p2"), article("wire", "p3")]
        self.assertEqual(coverage(rows, "focused")["single"], 1)
        rows.append(article("interview", "p2"))
        self.assertEqual(coverage(rows, "broad")["emerging"], 1)
        rows.append(article("interview", "p3", "separate-report"))
        self.assertEqual(coverage(rows, "broad")["comparable"], 1)
        self.assertFalse(coverage(rows, "broad")["coverage_pass"])
        rows += [article("a", "p4", event="launch"), article("b", "p5", event="delay")]
        self.assertTrue(coverage(rows, "broad")["coverage_pass"])

    def test_thresholds(self):
        rows = [dict(topic=i, coverage_pass=int(i < 7), state="ok", comparable=int(i < 4))
                for i in range(10)]
        cases = set(range(10))
        self.assertIn("meets coverage", verdict(rows, cases))
        rows[0]["comparable"] = 0
        self.assertIn("below", verdict(rows, cases))
        rows[0]["coverage_pass"] = ""
        self.assertEqual(verdict(rows, cases), "incomplete")

    def test_record_displaced_at_ten(self):
        rows = [dict(topic="t", lane=lane, rank=rank, primary="record", event="", origin="")
                for lane, rank in [("A", 8), ("D", 12)]]
        losses = [r for r in compare(rows) if r["safeguard_loss"]]
        self.assertEqual([(r["baseline"], r["cutoff"]) for r in losses], [("A", 10)])

    def test_pairing(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root / "topics.csv", [TOPIC])
            record = dict(start=NOW, seconds=1, status="ok", model="m", topic=TOPIC,
                          webLinks=[dict(start=2, url=URL), dict(start=1, url=URL+"2")])
            for n in range(2):
                collect.save(root / f"copom-chatgpt-{n}.json", record)
                collect.save(root / f"copom-news-{n}.json", dict(start=NOW, status="ok", items=[{"url": URL}]))
            lanes = retrieve.rankings(root, "copom", 0, {})
            self.assertEqual(lanes["D"], [retrieve.uid(URL+"2"), retrieve.uid(URL)])
            record["start"] = "2026-12-25T01:00:01+00:00"
            collect.save(root / "copom-chatgpt-1.json", record)
            self.assertNotIn("D", retrieve.rankings(root, "copom", 0, {}))
            with self.assertRaises(ValueError):
                retrieve.citations(record, {})

    def test_scoring(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root / "topics.csv", [TOPIC])
            key = retrieve.uid(URL)
            (root / "articles").mkdir()
            collect.save(root / "articles" / (key+".json"), dict(url=URL, seconds=2, publisher="p", status="readable"))
            record = dict(status="ok", start=NOW, seconds=1, usd=0, items=[dict(url=URL)])
            collect.save(root / "copom-news-0.json", record)
            social = [dict(id=i, postedAt="2026-12-10T00:00:00Z", text="Repeated") for i in range(2)]
            social.append(dict(id=3, postedAt=None))
            collect.save(root / "copom-reddit-0.json", dict(record, items=social))
            score(root)
            self.assertEqual(load(root, "scores.csv")[0]["state"], "partial")
            collect.save(root / "copom-news-1.json", record)
            score(root)
            self.assertEqual(load(root, "scores.csv")[0]["coverage_pass"], "")
            write(root / "review.csv", [dict(topic="copom", id=key, event="vote", origin="orig", reason="interview")], REVIEW)
            score(root)
            scores = load(root, "scores.csv")
            self.assertEqual(len(scores), 3)
            self.assertEqual(scores[2]["coverage_pass"], "1")
            self.assertEqual(scores[2]["returned"], "1")
            self.assertEqual(scores[2]["serial_s"], "4")
            data = load(root, "social.csv")[0]
            self.assertEqual((data["in_window"], data["missing_date"], data["repeated"]), ("2", "1", "1"))
            self.assertEqual(utc_date("2026-12-09T23:00:00-03:00"), "2026-12-10")

    def test_trial_order_and_budget(self):
        def respond(action, request):
            events.append(request["endpoint"])
            key = {"tinyfish": "results", "sft": "posts"}[request["provider"]]
            if "youtube" in request["endpoint"]:
                key = "videos"
            return dict(cost=dict(value=0, currency="USD"), status="COMPLETED",
                        providerResponse=dict(httpStatus=200), output={key: []})

        for n in (1, 2, 3):
            events = []
            with TemporaryDirectory() as tmp, patch("collect.inspect", return_value="test"), patch(
                "collect.post", side_effect=respond
            ), patch("gateway.capture", side_effect=lambda *args: events.append("A")), patch("builtins.print"):
                path = Path(tmp) / "run"
                collect.collect(path, True, n)
                self.assertEqual(len(events), 10)
                self.assertEqual(events.index("A"), 2 if n == 2 else 0)
                self.assertEqual(events[5:].index("A"), 0 if n == 2 else 2)
                self.assertEqual(len(collect.topics(path / "topics.csv")), 2)

    def test_device_output_and_cleanup(self):
        from gateway import capture
        record = dict(status="ok", topic=TOPIC, model="test", start=NOW, seconds=1,
                      webLinks=[dict(start=1, url=URL)])
        with TemporaryDirectory() as tmp, patch("gateway.adb") as adb:
            adb.side_effect = ["OK", json.dumps(record), json.dumps(record), "", ""]
            write(Path(tmp) / "topics.csv", [TOPIC])
            capture(Path(tmp), TOPIC)
            self.assertEqual(retrieve.rankings(Path(tmp), "copom", 0, {}), {"A": [retrieve.uid(URL)]})
            self.assertEqual(adb.call_args.args[3], "rmdir")

    def test_snapshot(self):
        from collections import Counter
        root = Path(__file__).resolve().parents[2] / "docs/plans/retrieval-2026-12-25"
        cases = {t["id"]: t for t in collect.topics(root / "topics.csv")}
        audit = load(root, "news.csv")
        scores = load(root, "scores.csv")
        calls = load(root, "calls.csv")
        self.assertEqual(len(calls), 40)
        self.assertTrue(all(c["status"] == "ok" and float(c["usd"]) == 0 for c in calls))
        self.assertEqual(len({r["id"] for r in audit}), 200)
        self.assertEqual(Counter(r["status"] for r in audit)["readable"], 150)
        self.assertEqual(len(scores), 30)
        for row in scores:
            sub = [r for r in audit if row["topic"] == r["topic"] and int(r["rank"]) <= int(row["cutoff"])]
            actual = coverage(sub, cases[row["topic"]]["kind"])
            for key, value in actual.items():
                self.assertEqual(row[key], str(value))
            self.assertEqual(int(row["primary"]), len({r["primary"] for r in sub if r["primary"]}))
            self.assertEqual(int(row["readable"]), sum(r["status"] == "readable" for r in sub))
        result = verdict([s for s in scores if s["cutoff"] == "20"], set(cases))
        self.assertEqual(result, "5/10 covered, 2/10 comparable, below threshold")
        social = [r for r in load(root, "social.csv") if r["cutoff"] == "10"]
        self.assertEqual(sum(int(r["in_window"]) for r in social), 126)
