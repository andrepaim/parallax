from datetime import datetime, timezone
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import bcb
import collect
import curate
import wsl
from retrieve import uid

URL = "https://example.org/report"
DAY = "2026-12-09"


def fixture(url, title, text, day=DAY):
    return dict(id=uid(url), url=url, final=url, publisher="example.org", status="readable",
                title=title, date=day, sentences=[text])


class DesktopTest(unittest.TestCase):
    def test_capture(self):
        with TemporaryDirectory() as tmp:
            folder = Path(tmp)
            key = folder / "key"
            key.write_text("MONID_API_KEY=fake-secret")
            key.chmod(0o644)
            with self.assertRaises(ValueError):
                wsl.read_key(key)
            key.chmod(0o600)
            codex = folder / "input.json"
            start = datetime.now(timezone.utc).isoformat()
            collect.save(codex, {k: [dict(query=t["query"], start=start, urls=[URL])] * 2
                                 for k, t in wsl.CASES.items()})
            cost = dict(currency="USD", value=0)
            spec = dict(collect.endpoint("news"), price=dict(type="PER_CALL", amount=cost))
            ok = dict(status="COMPLETED", providerResponse=dict(httpStatus=200),
                      cost=cost, output=dict(results=[dict(url=URL)]))
            run = folder / "run"
            with patch("collect.post", side_effect=[spec] + [ok]*4) as post:
                wsl.capture(run, codex, key)
                self.assertEqual([x.args[0] for x in post.call_args_list], ["inspect"] + ["run"]*4)
                self.assertEqual(len(list(wsl.local_trial(run))), 2)
                self.assertFalse(any("fake-secret" in p.read_text() for p in run.iterdir()))
                with self.assertRaises(FileExistsError):
                    wsl.capture(run, codex, key)
            cost["value"] = False
            with patch("collect.post", return_value=spec) as post, self.assertRaises(SystemExit):
                wsl.capture(folder / "blocked", codex, key)
            self.assertEqual(post.call_count, 1)

    def test_candidate_positions(self):
        rows = wsl.candidates([[URL]*2, [URL + "?utm_source=x"]], [[URL]])
        self.assertEqual(len(rows), 1)
        self.assertEqual(len(rows[0]["positions"]), 4)
        self.assertEqual(rows[0]["B"], 1)
        for invalid in ("http://example.org", "https://name@example.org", URL+"?token=secret"):
            rejected, safe = wsl.candidates([[invalid, URL]], [])
            self.assertIsNone(rejected["url"])
            self.assertEqual(safe["A"], 2)
            self.assertFalse(wsl.valid_url(invalid))

    def test_record_failure_and_rank(self):
        from http.client import IncompleteRead
        with patch("urllib.request.build_opener") as opener:
            opener.return_value.open.side_effect = IncompleteRead(b"")
            self.assertEqual(bcb.fetch(bcb.MEETING)["status"], "unverified")
        url = bcb.BANK + "/detalhenoticia/21352/nota"
        rows = wsl.candidates([[None, url]], [])
        result = curate.rank(wsl.CASES["copom"], rows, {uid(url): dict(id=uid(url), url=url, status="pdf")},
                             [dict(record=bcb.MEETING, status="unverified", ids=[uid(url)])])
        self.assertEqual(result["scores"]["5"]["D"]["discovered"], [bcb.MEETING])
        self.assertEqual(result["scores"]["5"]["D"]["records"], [])
        self.assertEqual(curate.event("pix", DAY, "forum pix", "x "*130 + "29a reuniao do forum pix"), "Nov 26")
        self.assertEqual(result["ranked"], [])
        self.assertEqual(rows[1]["D"], 2)
        for form in ["nº", "n.º", "n°"]:
            title = curate.normalize(f"Pix Resolução BCB {form} 587")
            self.assertEqual(curate.event("pix", DAY, title, ""), "Sep 18")

    def test_events_and_copies(self):
        titles = ["Pix contas-salário", "Pix Resolução BCB 587", "Pix Fórum Pix em 26 de novembro",
                  "Pix 29ª reunião do Fórum Pix", "Pix anexar documentos", "Pix por aproximação"]
        text = " ".join(str(i) for i in range(100))
        items = [fixture(URL+str(i), title, text if i in (2, 3) else "separate")
                 for i, title in enumerate(titles)]
        rows = wsl.candidates([[a["url"] for a in items]], [])
        result = curate.rank(wsl.CASES["pix"], rows, {a["id"]: a for a in items}, [])
        self.assertEqual(len(result["ranked"]), 4)
        self.assertEqual({r["event"] for r in rows if r.get("rank", 10) <= 3},
                         {"Sep 3", "Sep 18", "Nov 26"})
        self.assertEqual(rows[3]["duplicate_of"], rows[2]["id"])
        self.assertEqual(result["scores"]["5"]["A"]["stories"], 4)

    def test_exclusions(self):
        for title, day, reason in [("deve manter", DAY, "no event match"),
                                   ("mantém", "", "undated"),
                                   ("mantém", "2026-12-08", "outside window")]:
            row, = wsl.candidates([[URL]], [])
            item = fixture(URL, f"Copom {title} Selic em 13,75%", "lead", day)
            curate.evidence(wsl.CASES["copom"], row, item)
            self.assertEqual(row["reason"], reason)
        self.assertFalse(curate.event("pix", "2026-09-01", "pix contas salario", ""))

    def test_records(self):
        url = bcb.BANK + "/detalhenoticia/21352/nota"
        self.assertIsNone(bcb.identify(url.replace(".br", ".br.example")))
        with TemporaryDirectory() as tmp, patch("bcb.fetch") as fetch:
            docs = bcb.documents("copom", [], Path(tmp))
            self.assertEqual(docs[0]["status"], "absent")
            with self.assertRaises(FileNotFoundError):
                bcb.documents("copom", wsl.candidates([[url]], []), Path(tmp), offline=True)
            fetch.assert_not_called()
        item = dict(nro_reuniao=283, dataReferencia=DAY, titulo="Selic", textoComunicado="Selic " * 100)
        self.assertGreater(bcb.verify(bcb.MEETING, json.dumps(dict(conteudo=[item]))), 240)
        item["nro_reuniao"] = 282
        with self.assertRaises(ValueError):
            bcb.verify(bcb.MEETING, json.dumps(dict(conteudo=[item])))

    def test_offline_report(self):
        with TemporaryDirectory() as tmp, patch("wsl.fetch_articles") as fetch:
            path = Path(tmp)
            item = fixture(URL, "Copom mantém Selic em 13,75% <script>", "PRIVATE BODY")
            collect.save(path / (uid(URL)+".json"), item)
            for _ in range(2):
                wsl.rank(path, [("codex", "copom", [[URL]], [])], path)
            fetch.assert_not_called()
            self.assertNotIn("PRIVATE BODY", (path / "report.json").read_text())
            self.assertNotIn("<script>", (path / "index.html").read_text())
