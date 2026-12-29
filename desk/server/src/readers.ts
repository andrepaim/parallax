import { lookup } from "node:dns/promises";
import { get } from "node:https";
import { parse, parseFragment, type DefaultTreeAdapterTypes as Html } from "parse5";
import { articleUrl, clean, link, publicAddress, publisher, sentences } from "./links.js";
import { source, thread, type Story, type Source, type Thread } from "./model.js";
import { bounded, Monid } from "./monid.js";
import { day, Limit } from "./store.js";
import { NeedsText, ProviderError } from "./worker.js";
import { pageKey } from "./view.js";

type Data = Record<string, unknown>;
const obj = (a: unknown): Data => (a && typeof a === "object" && !Array.isArray(a) ? (a as Data) : {});
const list = (a: unknown) => (Array.isArray(a) ? a.map(obj) : []);
const str = (a: unknown) => (typeof a === "string" || typeof a === "number" ? String(a) : "");
const num = (a: unknown) => (Number.isSafeInteger(a) ? Number(a) : 0);
const blocked = () => new NeedsText("This page needs access. Paste its text to continue.");
const unavailable = () => new ProviderError("The page could not be read.");
const paid =
  /subscribe( now)? to (read|continue|keep)|(?:sign|log) in to (?:continue|keep|read)|(?<!no )subscription (?:is )?required|subscribers only|subscriber.only (article|story)|exclusive(?:ly)? (for|to) subscribers|assine para (continuar|ler)|exclusivo para assinantes|only (available )?to subscribers/i;
export function date(value: string, now = Date.now()) {
  let text = value.trim();
  const relative =
    /^(?:há |hace )?(\d{1,3}) (min|hour|hora|day|dia|día|week|semana)\p{L}*(?: ago| atrás)?$/iu.exec(text);
  if (relative)
    return new Date(
      now -
        Number(relative[1]) *
          (/min/i.test(text)
            ? 60000
            : /hour|hora/i.test(text)
              ? 3600000
              : /week|semana/i.test(text)
                ? 7 * day
                : day),
    )
      .toISOString()
      .slice(0, 10);
  const latin = /^(\d\d?) de (\p{L}{3})\p{L}*\.? de (\d{4})$/iu.exec(text);
  if (latin) {
    const n =
      [
        "jan ene",
        "fev feb",
        "mar",
        "abr",
        "mai may",
        "jun",
        "jul",
        "ago",
        "sep set",
        "out oct",
        "nov",
        "dez dic",
      ].findIndex((m) => m.includes(latin[2]!.toLowerCase())) + 1;
    text = latin[3] + "-" + String(n).padStart(2, "0") + "-" + latin[1]!.padStart(2, "0");
  }
  const iso = /^(\d{4}-\d\d-\d\d)(?:T.+)?$/.exec(text);
  const english = /^(?:[a-z]+ (\d{1,2}),|(\d{1,2}) [a-z]+) \d{4}$/i.exec(text);
  if (!iso && !english) return "";
  const time = Date.parse(text + (english ? " UTC" : ""));
  if (!Number.isFinite(time) || time > now + day) return "";
  const result = new Date(time).toISOString();
  if (iso && new Date(iso[1]!).toISOString().slice(0, 10) !== iso[1]) return "";
  if (english && Number(english[1] ?? english[2]) !== Number(result.slice(8, 10))) return "";
  return iso && text.length > 10 ? result.slice(0, 16) + "Z" : result.slice(0, 10);
}

export function approved(addresses: { address: string; family: number }[]) {
  if (!addresses.length || addresses.some((a) => !publicAddress(a.address))) throw unavailable();
  return addresses.find((a) => a.family === 4) ?? addresses[0]!;
}
// Pin the checked address for this connection. A redirect gets its own DNS check.
export async function direct(value: string, signal: AbortSignal) {
  let url = clean(value);
  const deadline = AbortSignal.any([signal, AbortSignal.timeout(20000)]);
  for (let i = 0; i <= 5; i++) {
    const target = approved(await lookup(url.hostname.replace(/^\[|\]$/g, ""), { all: true }));
    deadline.throwIfAborted();
    const response = await new Promise<import("node:http").IncomingMessage>((resolve, reject) => {
      get(
        url,
        {
          signal: deadline,
          agent: false,
          family: target.family,
          lookup: (_host, _opts, cb) => cb(null, target.address, target.family),
          headers: {
            Accept: "text/html,application/xhtml+xml",
            "User-Agent": "Parallax/0.2 (article reader)",
            DNT: "1",
            "Sec-GPC": "1",
            "Accept-Encoding": "identity",
          },
        },
        resolve,
      ).on("error", reject);
    });
    const status = response.statusCode ?? 0;
    try {
      if ([301, 302, 303, 307, 308].includes(status) && response.headers.location) {
        const next = new URL(response.headers.location, url);
        if (next.protocol !== "https:") throw unavailable();
        url = clean(next.href);
        continue;
      }
      if ([401, 402, 403, 407, 429, 451].includes(status)) throw blocked();
      const type = response.headers["content-type"] ?? "";
      if (
        status !== 200 ||
        !/^(text\/html|application\/xhtml\+xml)(?:;|$)/i.test(type) ||
        !["identity", undefined].includes(response.headers["content-encoding"])
      )
        throw unavailable();
      const parts: Buffer[] = [];
      let size = 0;
      for await (const chunk of response) {
        size += chunk.length;
        if (size > 2097152) throw unavailable();
        parts.push(chunk);
      }
      const charset = /charset=["']?([\w-]+)/i.exec(type)?.[1] ?? "utf-8";
      return { url: url.href, html: new TextDecoder(charset).decode(Buffer.concat(parts)) };
    } finally {
      response.destroy();
    }
  }
  throw unavailable();
}

function attr(el: Html.Element, key: string) {
  return el.attrs.find((a) => a.name === key)?.value ?? "";
}
function hidden(el: Html.Element) {
  return (
    [
      "script",
      "style",
      "iframe",
      "svg",
      "noscript",
      "template",
      "nav",
      "footer",
      "button",
      "form",
      "aside",
    ].includes(el.tagName) ||
    el.attrs.some((a) => a.name === "hidden") ||
    attr(el, "aria-hidden") === "true" ||
    /display:\s*none/i.test(attr(el, "style"))
  );
}
function text(node: Html.Node, depth = 0): string {
  if (depth > 64) return "";
  if ("value" in node) return node.value;
  if ("tagName" in node && (hidden(node) || node.tagName === "blockquote")) return "";
  if ("childNodes" in node)
    return node.childNodes
      .map((child) => text(child, depth + 1))
      .join(" ")
      .replace(/\s+/g, " ")
      .trim();
  return "";
}
function elements(node: Html.ParentNode, tag: string) {
  return node.childNodes.filter((n): n is Html.Element => "tagName" in n && n.tagName === tag && !hidden(n));
}
export function extract(url: string, html: string) {
  const root = parse(html);
  let og = "",
    title = "",
    heading = "",
    published = "",
    structured = "",
    denied = false;
  const paragraphs: string[] = [],
    main: string[] = [];
  function walk(node: Html.ParentNode, inside = false, depth = 0) {
    if (depth > 64) return;
    for (const el of node.childNodes) {
      if (!("tagName" in el)) continue;
      const key = attr(el, "property") || attr(el, "itemprop") || attr(el, "name"),
        value = attr(el, "content");
      if (key === "isAccessibleForFree" && value.toLowerCase() === "false") denied = true;
      if (el.tagName === "script" && attr(el, "type") === "application/ld+json") {
        const data = el.childNodes.map((n) => ("value" in n ? n.value : "")).join("");
        if (/"isAccessibleForFree"\s*:\s*(false|"false")/i.test(data)) denied = true;
        try {
          const entry = JSON.parse(data);
          const articles = (Array.isArray(entry) ? entry : (entry?.["@graph"] ?? [entry])).filter(
            (v: Data) =>
              /Article|BlogPosting/.test(str(v?.["@type"])) &&
              (v.headline === og || v.url === url || obj(v.mainEntityOfPage)["@id"] === url),
          );
          if (articles.length === 1) structured = str(articles[0].datePublished);
        } catch {}
      }
      if (hidden(el)) continue;
      if (el.tagName === "meta" && key === "og:title") og ||= value;
      if (
        el.tagName === "meta" &&
        ["article:published_time", "datePublished", "pubdate", "publishdate", "date"].includes(key)
      )
        published ||= value;
      if (el.tagName === "time" && (key === "datePublished" || el.attrs.some((a) => a.name === "pubdate")))
        published ||= attr(el, "datetime");
      if (el.tagName === "title") title ||= text(el);
      if (el.tagName === "h1") heading ||= text(el);
      if (el.tagName === "p") {
        const line = text(el);
        if (line && !elements(el, "a").some((a) => text(a) === line)) {
          paragraphs.push(line);
          if (inside) main.push(line);
        }
      } else
        walk(
          el,
          inside ||
            ["article", "main"].includes(el.tagName) ||
            key === "articleBody" ||
            attr(el, "role") === "main" ||
            /article-body|story-body|materia-conteudo/.test(attr(el, "class")),
          depth + 1,
        );
    }
  }
  walk(root);
  title = (og || heading || title).trim().slice(0, 500);
  if (
    denied ||
    paid.test(title + " " + paragraphs.join(" ")) ||
    /^(access denied|forbidden|sign in|log in|subscribe|assine|entrar|faça login|acesso negado)\b/i.test(
      title,
    )
  )
    throw blocked();
  const lines = sentences([...new Set(main.length ? main : paragraphs)].join("\n"));
  if (!title || lines.length < 3 || lines.join("").length < 240) return;
  return {
    url,
    title,
    publisher: publisher(url),
    sentences: lines,
    published: date(published || structured),
  };
}

export function xPost(raw: Data, url: string) {
  const account = /^https?:\/\/(?:www\.|mobile\.)?(?:twitter|x)\.com\/([a-z0-9_]{1,15})\/?$/i.exec(
    str(raw.author_url).split(/[?#]/)[0]!,
  )?.[1];
  if (!account) throw blocked();
  const id = link(url).key.slice(2);
  const quote = elements(parseFragment(str(raw.html)), "blockquote").find((b) =>
    attr(b, "class").split(/\s+/).includes("twitter-tweet"),
  );
  if (!quote) throw blocked();
  const p = elements(quote, "p")[0],
    links = elements(quote, "a");
  const canonical = "https://x.com/" + account + "/status/" + id;
  const urls = links.map((a) => attr(a, "href"));
  if ("url" in raw) urls.push(str(raw.url));
  const by = quote.childNodes
    .map((n) => ("value" in n ? n.value : ""))
    .join("")
    .trim()
    .match(/\(@(\w+)\)$/)?.[1];
  if (
    !p ||
    links.length > 1 ||
    (by && by.toLowerCase() !== account.toLowerCase()) ||
    ["id", "id_str"].some((k) => k in raw && str(raw[k]) !== id) ||
    (urls.length ? urls : [url]).some((u) => link(u).url.toLowerCase() !== canonical.toLowerCase())
  )
    throw blocked();
  const body = text(p);
  if (!body) throw blocked();
  return { url: canonical, author: "@" + account, title: body, sentences: sentences(body) };
}
export type Hit = { url: string; title: string; date: string };
export type Topic = NonNullable<Story["topic"]>;
const match = (topic: Topic, value: string) =>
  !topic.names.length || topic.names.some((name) => value.toLowerCase().includes(name.toLowerCase()));

export class Readers {
  constructor(readonly monid: Monid) {}
  async page(value: string, signal: AbortSignal) {
    const { url, html } = await direct(value, signal);
    const result = extract(url, html);
    if (result) return result;
    if (this.monid.available) {
      const [page] = await this.monid.run("pages", { urls: [url], per_url_timeout_ms: 15000 }, signal);
      if (page && page.url === url && str(page.title)) {
        const body = str(page.text);
        if (paid.test(body)) throw blocked();
        const lines = sentences(
          body
            .split("\n")
            .filter((s) => !/^\s*[#*|!-]/.test(s) && s.length >= 25)
            .join("\n")
            .replace(/\[([^\]]+)\]\([^)]+\)/g, "$1"),
        );
        const final = articleUrl(str(page.final_url)) ?? url;
        if (lines.length >= 3 && lines.join("").length >= 240)
          return {
            url: final,
            publisher: publisher(final),
            title: str(page.title).slice(0, 500),
            sentences: lines,
            published: date(str(page.published_date)),
          };
      }
    }
    throw unavailable();
  }
  private async json(url: string, signal: AbortSignal) {
    const res = await fetch(url, {
      redirect: "error",
      signal: AbortSignal.any([signal, AbortSignal.timeout(12000)]),
    });
    if (!res.ok || !res.headers.get("content-type")?.includes("json")) throw unavailable();
    return bounded(res, url.startsWith("https://publish.x.com") ? 262144 : 2097152);
  }
  async open(s: Story, signal: AbortSignal) {
    if (s.seed.sentences.length) return;
    const { site, url, key } = link(s.seed.url);
    let h: Thread | undefined;
    try {
      if (site === "ARTICLE") {
        const page = await this.page(url, signal);
        s.sources.push(
          source.parse({ ...page, id: s.nextId++, state: "READ", origin: "SAVED", addedAt: Date.now() }),
        );
        Object.assign(s.seed, {
          url: page.url,
          title: page.title,
          author: page.publisher,
          published: page.published,
          sentences: page.sentences.slice(0, 8),
        });
      } else if (site === "X") {
        const params = new URLSearchParams({
          url: url.replace("x.com/", "twitter.com/"),
          omit_script: "true",
          hide_thread: "true",
          dnt: "true",
        });
        Object.assign(s.seed, xPost(await this.json("https://publish.x.com/oembed?" + params, signal), url));
        h = thread.parse({
          site,
          url: s.seed.url,
          id: "x-" + key.slice(2),
          title: "Replies to " + s.seed.author,
        });
      } else if (site === "REDDIT") {
        const post = (await this.monid.run("post", { post: url }, signal))[0]!;
        if (!str(post.title)) throw blocked();
        Object.assign(s.seed, {
          title: str(post.title),
          author: "u/" + str(obj(post.author).handle),
          published: date(str(post.postedAt)),
          sentences: [post.title, ...sentences(str(post.text))],
        });
        h = thread.parse({
          site,
          url,
          id: "reddit-" + key.slice(7),
          title: s.seed.title,
          total: num(post.comments),
        });
      } else {
        const id = new URL(url).searchParams.get("id")!;
        const item = await this.json("https://hn.algolia.com/api/v1/items/" + id, signal);
        const body = text(parseFragment(str(item.text))),
          title = str(item.title) || body.slice(0, 160);
        if (!title) throw blocked();
        Object.assign(s.seed, {
          title,
          author: str(item.author),
          published: date(str(item.created_at)),
          sentences: [title, ...sentences(body)],
        });
        const outbound = articleUrl(str(item.url));
        if (outbound) {
          s.seed.outbound = outbound;
          s.sources.push(
            source.parse({ id: s.nextId++, url: outbound, origin: "LINKED", publisher: publisher(outbound) }),
          );
        }
        if (!item.story_id || str(item.story_id) === id) h = this.hn(item);
      }
    } catch (e) {
      if (e instanceof Limit) throw e;
      throw blocked();
    }
    if (h) {
      s.threads = [h];
      if (!h.comments.length)
        await this.comments(h, AbortSignal.any([signal, AbortSignal.timeout(9000)])).catch(() => {});
    }
  }
  private hn(item: Data) {
    const id = str(item.id);
    const queue = list(item.children);
    const h = thread.parse({
      site: "HACKER_NEWS",
      id: "hn-" + id,
      url: "https://news.ycombinator.com/item?id=" + id,
      title: str(item.title),
      readAt: Date.now(),
    });
    for (const child of queue) {
      for (const sub of list(child.children)) queue.push(sub);
      const body = text(parseFragment(str(child.text)));
      if (body.length >= 15 && child.author && child.id && h.comments.length < 50)
        h.comments.push({
          id: str(child.id),
          author: str(child.author),
          text: body.slice(0, 1200),
          posted: date(str(child.created_at)),
          likes: 0,
        });
    }
    h.total = queue.length;
    return h;
  }
  async comments(h: Thread, signal: AbortSignal) {
    const fresh =
      h.site === "HACKER_NEWS"
        ? this.hn(
            await this.json(
              "https://hn.algolia.com/api/v1/items/" + encodeURIComponent(h.id.slice(3)),
              signal,
            ),
          ).comments
        : (
            await this.monid.run(
              h.site === "X" ? "x" : "comments",
              { post: h.url, limit: h.site === "X" ? 50 : 25 },
              signal,
            )
          ).map((c) => ({
            id: str(c.id),
            author: str(c.author) || str(obj(c.author).handle),
            text: str(c.text)
              .replace(/^(?:@\w+\s+)+/, "")
              .slice(0, 1200),
            likes: num(c.likes),
            posted: date(str(c.postedAt)),
          }));
    for (const c of fresh)
      if (c.id && c.author && c.text.length >= 15 && !h.comments.some((old) => old.id === c.id))
        h.comments.push(c);
    h.readAt = Date.now();
    h.total = Math.max(h.total, h.comments.length);
  }
  async discuss(s: Story, signal: AbortSignal) {
    const topic = s.topic;
    if (!topic) return;
    const query = topic.discussion || topic.names.slice(0, 3).join(" ");
    const add = (h: Thread) => {
      if (!s.threads.some((other) => other.id === h.id)) s.threads.push(h);
    };
    if (query && s.threads.length < 3) {
      const posts = await this.monid
        .run("reddit", { query, sort: "relevance", postedWithin: "this-month", limit: 10 }, signal)
        .catch(() => []);
      for (const post of posts.sort((a, b) => num(b.comments) - num(a.comments))) {
        if (num(post.comments) < 10 || !match(topic, str(post.title) + " " + str(post.text))) continue;
        try {
          const l = link(str(post.url));
          if (l.site === "REDDIT") {
            add(
              thread.parse({
                id: "reddit-" + l.key.slice(7),
                site: l.site,
                url: l.url,
                title: str(post.title),
                total: post.comments,
              }),
            );
            break;
          }
        } catch {}
      }
      const params = new URLSearchParams({
        tags: "story",
        query,
        numericFilters: "num_comments>15,created_at_i>" + Math.floor((Date.now() - 60 * day) / 1000),
      });
      const result = await this.json("https://hn.algolia.com/api/v1/search?" + params, signal).catch(
        () => undefined,
      );
      const hit = list(result?.hits)
        .filter((p) => match(topic, str(p.title) + " " + str(p.url)))
        .sort((a, b) => num(b.num_comments) - num(a.num_comments))[0];
      if (hit && /^\d+$/.test(str(hit.objectID)))
        add(
          thread.parse({
            id: "hn-" + hit.objectID,
            site: "HACKER_NEWS",
            url: "https://news.ycombinator.com/item?id=" + hit.objectID,
            title: str(hit.title),
            total: num(hit.num_comments),
          }),
        );
    }
    for (const h of s.threads.slice(0, 4))
      if (!h.readAt || (Date.now() - h.readAt > 18000000 && Date.now() - s.savedAt < 14 * day))
        await this.comments(h, signal).catch(() => {});
  }
  async search(
    topic: Pick<Topic, "searchLanguage" | "country">,
    query: string,
    news: boolean,
    signal: AbortSignal,
    after?: string,
  ): Promise<Hit[]> {
    const result = await this.monid.run(
      "search",
      {
        query: query.slice(0, 300),
        domain_type: news ? "news" : "web",
        language: topic.searchLanguage,
        location: topic.country,
        after_date: after,
      },
      signal,
    );
    return result.map((r) => ({ url: str(r.url), title: str(r.title), date: str(r.date) }));
  }
}
export function candidates(s: Story, hits: Hit[], origin: Source["origin"], max: number) {
  const known = new Set([s.seed.url, ...s.sources.map((p) => p.url)].map(pageKey)),
    per = new Map<string, number>();
  let added = 0;
  for (const hit of hits) {
    const url = articleUrl(hit.url);
    if (!url || known.has(pageKey(url))) continue;
    const domain = publisher(url),
      n = per.get(domain) ?? 0;
    if (n >= 2) continue;
    known.add(pageKey(url));
    per.set(domain, n + 1);
    s.sources.push(
      source.parse({
        id: s.nextId++,
        url,
        title: hit.title.slice(0, 300),
        published: date(hit.date),
        publisher: domain,
        origin,
        addedAt: Date.now(),
      }),
    );
    if (++added === max) break;
  }
}
