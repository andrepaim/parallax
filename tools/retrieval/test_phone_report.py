import unittest

from collect import topics
from phone_report import check


class PhoneReportTest(unittest.TestCase):
    def test_partial_export_and_bad_merge(self):
        a, b = "https://a.test/one", "https://b.test/two"
        pages = [dict(provider=provider, page=n, start="2026-12-25T10:00:00Z", urls=[url])
                 for provider, url in [("chatgpt", a), ("news", b)] for n in range(2)]
        item = dict(topic=topics()[0], pages=pages, chatFirst=True, merged=[a, b],
                    access={"a.test/one": "readable", "b.test/two": "restricted"})
        report = dict(format="parallax-lab-1", model="fixture", planned=2, round=1, results=[item])
        self.assertIn("D 1/2", check(report)["copom", 10][1])
        item["access"] = {}
        self.assertIn("D ?/2", check(report)["copom", 10][1])
        item["merged"] = [b, a]
        with self.assertRaises(ValueError):
            check(report)
