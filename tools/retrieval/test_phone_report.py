import unittest

from collect import topics
from phone_report import check, with_pix_retries


class PhoneReportTest(unittest.TestCase):
    def test_pix_retry_only_finishes_a_matching_partial_round(self):
        def report(case, start):
            chat_first = case == "copom"
            order = ["chatgpt", "news"] if chat_first else ["news", "chatgpt"]
            urls = {name: f"https://{name}.test/{case}" for name in order}
            pages = [dict(provider=name, page=n, start=start, urls=[urls[name]])
                     for name in order for n in range(2)]
            item = dict(topic=next(t for t in topics() if t["id"] == case), pages=pages,
                        chatFirst=chat_first, merged=list(urls.values()), access={})
            return dict(format="parallax-lab-1", model="fixture", planned=2 if chat_first else 1,
                        round=3, results=[item])

        original = report("copom", "2026-12-25T10:00:00Z")
        retry = report("pix", "2026-12-25T10:10:00Z")
        complete, = with_pix_retries([retry, original])
        self.assertIn(("pix", 20), check(complete))
        self.assertEqual(1, len(original["results"]))
        for invalid in ([retry], [complete, retry], [original, retry, retry],
                        [original, dict(retry, model="other")], [original, dict(retry, round=1)],
                        [original, dict(original, planned=1)],
                        [original, report("pix", "2026-12-25T11:01:00Z")]):
            with self.assertRaises(ValueError):
                with_pix_retries(invalid)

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
