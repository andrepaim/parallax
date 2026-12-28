import ip from "ipaddr.js";
import { isIP } from "node:net";
import { getDomain } from "tldts";
import type { Story, Source } from "./model.js";
import { Problem } from "./http.js";
import { pageKey } from "./view.js";

export function publicAddress(value: string) {
  if (!isIP(value)) return false;
  const addr = ip.parse(value);
  if (addr.range() !== "unicast") return false;
  const b = addr.toByteArray();
  if (b.length === 4) return !(b[0] === 192 && b[1] === 0 && b[2] === 0);
  return (
    b[0]! >= 32 &&
    b[0]! < 64 &&
    !(b[0] === 32 && (b[1] === 2 || (b[1] === 1 && b[2]! <= 1))) &&
    !(b[0] === 63 && b[1] === 255)
  );
}
const invalid = () => new Problem(400, "invalid_link", "Enter a public HTTPS article URL.");
export function clean(value: string) {
  const u = URL.parse(value);
  if (!u || u.username || u.password || u.port || !["http:", "https:"].includes(u.protocol)) throw invalid();
  const host = u.hostname.replace(/\.$/, "").replace(/^\[|\]$/g, "");
  if (
    isIP(host)
      ? !publicAddress(host)
      : !host.includes(".") || /\.(localhost|local|internal|test|invalid|onion)$/.test(host)
  )
    throw invalid();
  u.protocol = "https:";
  u.hash = "";
  const parts = u.search
    .slice(1)
    .split("&")
    .filter(
      (p) =>
        !/^(utm_.*|fbclid|gclid|dclid|msclkid|mc_cid|mc_eid|igshid|_ga|_gl)$/i.test(
          new URLSearchParams(p).keys().next().value ?? "",
        ),
    );
  u.search = parts.join("&");
  return u;
}
export function publisher(raw: string) {
  const u = new URL(raw);
  const domain = getDomain(u.hostname, { allowPrivateDomains: true }) ?? u.hostname;
  return domain === "bbc.co.uk" ? "bbc.com" : domain;
}
export function articleUrl(raw: string) {
  try {
    const u = clean(raw);
    if (
      !u.pathname.replaceAll("/", "") ||
      [
        "youtube.com",
        "youtu.be",
        "facebook.com",
        "instagram.com",
        "tiktok.com",
        "linkedin.com",
        "x.com",
        "twitter.com",
        "reddit.com",
        "threads.net",
        "threads.com",
        "pinterest.com",
        "news.google.com",
        "t.co",
        "news.ycombinator.com",
      ].some((d) => u.hostname === d || publisher(u.href) === d)
    )
      return;
    return u.href;
  } catch {
    return;
  }
}
export function link(raw: string): { site: Story["seed"]["site"]; url: string; key: string } {
  const value = /^https?:\/\//i.test(raw) ? raw : "https://" + raw;
  const u = clean(value),
    host = u.hostname.replace(/^(www|old|new|m|mobile)\./, "");
  if (host === "x.com" || host === "twitter.com") {
    const m =
      /^https?:\/\/(?:(?:www|mobile)\.)?(?:x|twitter)\.com\/([a-z0-9_]{1,15}|i\/web)\/status\/([1-9]\d{0,18})(?:\/(?:photo|video)\/[1-4])?\/?(?:[?#].*)?$/i.exec(
        value,
      );
    if (!m || value.length > 4096 || BigInt(m[2]!) > 9223372036854775807n)
      throw new Problem(
        400,
        "invalid_link",
        "Paste the link to one X post. Profiles and lists can’t be saved.",
      );
    return {
      site: "X",
      url: "https://x.com/" + (m[1] === "i/web" ? "i" : m[1]) + "/status/" + m[2],
      key: "x:" + m[2],
    };
  }
  if (host === "reddit.com" || host === "redd.it") {
    const m = /^(\/(?:r|user)\/[^/]+)?\/comments\/([a-z0-9]{4,12})(?:\/.*)?$/i.exec(u.pathname);
    const short = host === "redd.it" ? /^\/([a-z0-9]{4,12})\/?$/i.exec(u.pathname) : null;
    const id = (short?.[1] ?? m?.[2])?.toLowerCase();
    if (!id) throw invalid();
    return {
      site: "REDDIT",
      url: "https://www.reddit.com" + (m?.[1] ?? "") + "/comments/" + id + "/",
      key: "reddit:" + id,
    };
  }
  const id = u.searchParams.get("id");
  if (host === "news.ycombinator.com" && u.pathname === "/item" && id && /^\d{1,12}$/.test(id)) {
    const url = "https://news.ycombinator.com/item?id=" + id;
    return { site: "HACKER_NEWS", url, key: url };
  }
  return { site: "ARTICLE", url: u.href, key: u.href };
}
export function sentences(text: string) {
  return text
    .slice(0, 24000)
    .split(/\n+|(?<=[.!?。！？])\s+/u)
    .map((s) => s.trim())
    .filter(Boolean)
    .slice(0, 160);
}
export function inputs(text: string) {
  const parts = text.trim().split(/\s+/);
  if (parts.length <= 20 && parts.every((p) => /^(https?:\/\/|[a-z0-9.-]+\.[a-z]{2,}\/)/i.test(p))) {
    const keys = new Set<string>();
    return parts
      .map(link)
      .filter((l) => !keys.has(l.key) && keys.add(l.key))
      .map(({ key, ...seed }) => ({ key, seed }));
  }
  if (text.trim().length < 40)
    throw new Problem(400, "short_text", "Paste a link, or at least a sentence or two of text.");
  const lines = sentences(text);
  return [
    { key: null, seed: { site: "TEXT", title: lines[0]!.slice(0, 160), sentences: lines, pasted: true } },
  ];
}

function shingles(page: Source) {
  const words =
    page.sentences
      .join(" ")
      .toLowerCase()
      .match(/[\p{L}\p{N}]+/gu) ?? [];
  return new Set(words.slice(4).map((_, i) => words.slice(i, i + 5).join(" ")));
}
export function classify(s: Story, page: Source) {
  if (page.state !== "READ") return;
  const words = shingles(page);
  for (const other of s.sources) {
    if (other.id === page.id || other.state !== "READ") continue;
    const old = shingles(other),
      size = Math.min(words.size, old.size);
    if (
      pageKey(other.url) === pageKey(page.url) ||
      (size && [...words].filter((w) => old.has(w)).length / size > 0.72)
    ) {
      page.state = "COPY";
      page.copyOf = other.id;
      page.reason = "Repeats the report by " + other.publisher + ".";
      page.sentences = [];
      return;
    }
  }
}
