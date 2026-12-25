"""Read only the frozen trial's Banco Central targets, when actually discovered."""
from http.client import HTTPException
from html.parser import HTMLParser
import json
from pathlib import Path
import subprocess
import sys
import time
from urllib.parse import parse_qs, quote, urlsplit
import urllib.request


BANK = "https://www.bcb.gov.br"
FORUM = "/content/estabilidadefinanceira/pix/Forum_Pix_Plenaria/20261126-Forum_Pix.pdf"
# Match issuer + instrument, then verify returned data independently of the URL.
NORMS = {
    "IN 774": ("Instrução Normativa BCB", 774, "2026-09-03"),
    "Resolution 587": ("Resolução BCB", 587, "2026-09-18"),
}
MEETING = "Copom 283"
SLIDES = "Pix forum 2026-11-26"
TARGETS = {"copom": [MEETING], "pix": [*NORMS, SLIDES]}


def identify(url):
    u = urlsplit(url)
    if u.hostname not in {"bcb.gov.br", "www.bcb.gov.br"}:
        return None
    path = "/" + u.path.lstrip("/")
    if path == FORUM:
        return SLIDES
    if path == "/detalhenoticia/21352/nota":
        return MEETING
    if path == "/estabilidadefinanceira/exibenormativo":
        params = parse_qs(u.query)
        for name, (kind, number, _) in {**NORMS, MEETING: ("Comunicado", 46470, "")}.items():
            if params.get("tipo") == [kind] and params.get("numero") == [str(number)]:
                return name
    return None


def endpoint(name):
    if name == SLIDES:
        return BANK + FORUM
    if name == MEETING:
        return BANK + "/api/servico/sitebcb/copom/comunicados_detalhes?nro_reuniao=283"
    kind, number, _ = NORMS[name]
    return BANK + f"/api/conteudo/app/normativos/exibenormativo?p1={quote(kind)}&p2={number}"


class PlainText(HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts = []

    def handle_data(self, data):
        self.parts.append(data)


def verify(name, data):
    if name == SLIDES:
        if not data.startswith(b"%PDF-"):
            raise ValueError("Unexpected PDF format")
        result = subprocess.run([sys.executable, "-I", str(Path(__file__).resolve())],
                                input=data, capture_output=True, check=True, timeout=18, env={})
        text = result.stdout.decode()
        if "Fórum Pix" not in text or "26 de novembro de 2026" not in text:
            raise ValueError("Unexpected forum")
    else:
        row, = json.loads(data)["conteudo"]
        parser = PlainText()
        if name == MEETING:
            if row["nro_reuniao"] != 283 or row["dataReferencia"] != "2026-12-09" or "Selic" not in row["titulo"]:
                raise ValueError("Unexpected meeting")
            parser.feed(row["textoComunicado"])
        else:
            kind, number, date = NORMS[name]
            if (row["Tipo"], row["Numero"], row["Data"][:10]) != (kind, number, date):
                raise ValueError("Unexpected instrument")
            parser.feed(row["Texto"])
        text = " ".join(" ".join(parser.parts).split())
        if ("selic" if name == MEETING else "pix") not in text.lower():
            raise ValueError("Wrong scope")
    if len(text) < 240:
        raise ValueError("Insufficient text")
    return len(text)


def fetch(name):
    from collect import NoRedirect
    # Only fixed public URLs, with no request credentials or redirects.
    start = time.monotonic()
    info = dict(record=name, source=endpoint(name))
    try:
        limit = (8 if name == SLIDES else 2) * 1024 * 1024
        with urllib.request.build_opener(NoRedirect).open(info["source"], timeout=15) as response:
            data = response.read(limit+1)
        if len(data) > limit:
            raise ValueError("Too large")
        info.update(characters=verify(name, data), status="verified")
    except (ValueError, KeyError, TypeError, OSError, HTTPException, subprocess.SubprocessError) as exc:
        info.update(status="unverified", error=type(exc).__name__)
    return dict(info, seconds=round(time.monotonic()-start, 3))


def documents(case, rows, cache, offline=False):
    from collect import save
    result = []
    for name in TARGETS[case]:
        found = [r for r in rows if r["url"] and identify(r["url"]) == name]
        if not found:
            result.append(dict(record=name, status="absent", ids=[]))
            continue
        path = cache / (name.replace(" ", "-") + ".json")
        if not offline and not path.exists():
            save(path, fetch(name))
        result.append(dict(json.loads(path.read_text()), ids=[r["id"] for r in found]))
    return result


if __name__ == "__main__":
    # Bounded subprocess for the bank's public PDF. No files or network are needed here.
    import resource
    import io
    resource.setrlimit(resource.RLIMIT_AS, (512 << 20, 512 << 20))
    resource.setrlimit(resource.RLIMIT_CPU, (12, 12))
    from pypdf import PdfReader
    pdf = PdfReader(io.BytesIO(sys.stdin.buffer.read(8 << 20)))
    for page in pdf.pages[:60]:
        print(" ".join(page.extract_text().split())[:4000])
