"""Explainable screening for the two frozen Portuguese trials. No provider calls."""
from datetime import date
import re
import unicodedata
from urllib.parse import urlsplit

from retrieve import merge, uid


def normalize(text):
    return " ".join(re.findall("[a-z0-9]+", unicodedata.normalize("NFKD", text.lower())
                               .encode("ascii", "ignore").decode()))


def published(article):
    # A full path date or leading dateline is weaker evidence than metadata.
    try:
        return date.fromisoformat(article["date"][:10]).isoformat(), "metadata"
    except (KeyError, TypeError, ValueError):
        pass
    path = urlsplit(article["final"]).path
    match = re.search(r"/(20\d\d)[/-](\d\d?)[/-](\d\d?)(?:/|-|$)", path)
    lead = re.match(r"(\d\d?)/(\d\d?)/(20\d\d)\s+\|", article["sentences"][0])
    try:
        if match:
            return date(*map(int, match.groups())).isoformat(), "path"
        if lead:
            return date(*map(int, lead.groups()[::-1])).isoformat(), "dateline"
    except ValueError:
        pass
    return "", ""


def event(case, day, title, body):
    """Require a specific action in the headline/lead, not just a topic keyword."""
    lead = title + " " + body[:1200]
    if case == "copom":
        if (re.search(r"\b(ata|deve|devera|pode|previsao|expectativa|vai manter)\b", title)
                or (day > "2026-12-09" and re.search(r"\bata\b", body[:350]))):
            return ""
        if (re.search(r"\b(bc|banco central|copom)\b", lead)
                and re.search(r"\b(selic|juros)\b", lead)
                and re.search(r"\b13 75\b", lead)
                and re.search(r"\b(mantem|manteve|mantendo|manutencao|segura|ao manter|decidiu manter)\b",
                              title)):
            return "Dec 9"
    elif case == "pix" and re.search(r"\bpix\b", lead):
        text = title + " " + body
        if day >= "2026-11-26":
            for forum in re.finditer(r"\bforum pix\b", text):
                around = text[max(0, forum.start()-100):forum.end()+100]
                if (re.search(r"\b(29a? (reuniao|plenaria)|26 (de novembro|11))\b", around)
                        or (day <= "2026-11-27" and re.search(r"\b26\b", around))):
                    return "Nov 26"
        if day >= "2026-09-18" and re.search(
                r"\b(resolucao (bcb )?(n ?o? )?587|contas? salario|cobranca hibrida|"
                r"marcacao de fraude|excluidas do sistema pix)\b", lead):
            return "Sep 18"
        if day >= "2026-09-03" and re.search(
                r"\b((in|instrucao normativa) (bcb )?(n ?o? )?774|anexar documentos|"
                r"publicidade (em |nos )?comprovantes|comprovantes.{0,90}publicidade)\b", lead):
            return "Sep 3"
    return ""


def evidence(topic, row, article):
    row.update(status=article["status"], event="", reason=article["status"])
    if article["status"] != "readable":
        return
    day, source = published(article)
    body = normalize(" ".join(article["sentences"]))
    words = body.split()
    row.update(date=day, date_source=source, title=article["title"], publisher=article["publisher"],
               _final=uid(article["final"]), _grams=set(zip(*(words[i:] for i in range(5)))))
    if not day:
        row["reason"] = "undated"
    elif not topic["start"] <= day <= topic["end"]:
        row["reason"] = "outside window"
    else:
        row["event"] = event(topic["id"], day, normalize(row["title"]), body)
        row["reason"] = "eligible" if row["event"] else "no event match"


def same_story(a, b):
    if a["_final"] == b["_final"]:
        return True
    x, y = a["_grams"], b["_grams"]
    smaller = min(len(x), len(y))
    return smaller >= 40 and len(x & y) > 0.72 * smaller


def preference(row):
    # Reward discovery by both sources without letting one very high rank dominate.
    score = sum(1 / (60 + row[k]) for k in ("A", "B") if k in row)
    return (not row["event"], row["date_source"] != "metadata", -score, row["id"])


def rank(topic, rows, articles, documents):
    verified = {doc["record"] for doc in documents if doc["status"] == "verified"}
    records = {key: doc["record"] for doc in documents for key in doc["ids"]}
    for row in rows:
        key = row["id"]
        if not row["url"]:
            row.update(status="rejected", reason="rejected", event="")
            continue
        article = articles[key]
        if article["id"] != key or uid(article["url"]) != key:
            raise ValueError("Reader cache mismatch")
        evidence(topic, row, article)
        if key in records:
            row.update(event="", reason="official", record=records[key])

    # Compare directly with each representative. A bridge article cannot join two groups.
    representatives = []
    news = [r for r in rows if r["status"] == "readable" and "record" not in r]
    for row in sorted(news, key=preference):
        match = next((r for r in representatives if same_story(row, r)), None)
        if match:
            row.update(reason="duplicate", duplicate_of=match["id"])
        else:
            representatives.append(row)
    for row in rows:
        row.pop("_grams", None)
        row.pop("_final", None)

    def by_lane(lane):
        return sorted((r for r in rows if lane in r), key=lambda r: r[lane])

    a, b = [[r["id"] for r in by_lane(lane)] for lane in ("A", "B")]
    alternate = merge(a, b) if topic["id"] == "copom" else merge(b, a)
    index = {r["id"]: r for r in rows}
    for pos, key in enumerate(alternate, 1):
        index[key]["D"] = pos

    pool = [r for r in representatives if r["event"]]
    events, publishers = set(), set()
    ranked = []
    while pool and len(ranked) < 20:
        best = min(pool, key=lambda r: (r["event"] in events, r["publisher"] in publishers,
                                        preference(r)))
        pool.remove(best)
        ranked.append(best["id"])
        best.update(rank=len(ranked), reason="selected")
        events.add(best["event"])
        publishers.add(best["publisher"])

    def metrics(keys):
        items = [index[k] for k in keys]
        matched = [r for r in items if r["event"]]
        return dict(shown=len(keys), readable=sum(r["status"] == "readable" for r in items),
                    discovered=sorted({r["record"] for r in items if "record" in r}),
                    records=sorted({r["record"] for r in items if r.get("record") in verified}),
                    stories=len({r.get("duplicate_of", r["id"]) for r in matched}),
                    events=sorted({r["event"] for r in matched}))

    lists = {"A": a, "B": b, "D": alternate,
             "D readable": [k for k in alternate if index[k]["status"] == "readable"],
             "Curated": ranked}
    scores = {str(n): {label: metrics(keys[:n]) for label, keys in lists.items()}
              for n in (5, 10, 20)}
    return dict(topic=topic["id"], rows=rows, documents=documents, scores=scores, ranked=ranked)
