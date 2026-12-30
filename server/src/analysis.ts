import { event, type Source, type Story, type Ref } from "./model.js";
import type { Ask } from "./codex.js";
import type { Replies } from "./replies.js";
import { ProviderError } from "./worker.js";

const data = (value: string) => value.replaceAll("<", "‹").replaceAll(">", "›").replace(/\s+/g, " ");
const brief = (v: string, n: number) => v.trim().replace(/\s+/g, " ").slice(0, n);
const distinct = <T>(values: T[]) => [...new Set(values)];
export const wrap = (lines: string[]) => "<data>\n" + lines.map(data).join("\n") + "\n</data>";
export const original = (s: Story) => [
  "Original topic: " + (s.topic?.name ?? ""),
  "Saved title: " + s.seed.title.slice(0, 500),
  "Saved text: " + s.seed.sentences.join(" ").slice(0, 3500),
];
const listed = (s: Story) => [
  "Story: " + (s.topic?.name ?? ""),
  "Listed question: " + s.question,
  "Listed positions:",
  ...s.positions.map((p) => "id " + p.id + ": " + p.name + ". " + p.summary),
  "Listed events:",
  ...s.events.map((e) => "id " + e.id + ": " + e.date + " " + e.title),
];
const validDay = (v: string) => {
  if (!/^\d{4}(-\d\d(-\d\d)?)?$/.test(v) || +v.slice(0, 4) < 1000 || +v.slice(0, 4) > 2200) return "";
  const full = v + "-01-01".slice(v.length - 4),
    time = Date.parse(full);
  return Number.isFinite(time) && new Date(time).toISOString().startsWith(full) ? v : "";
};
export function corpus(s: Story, pages: Source[], answer = false) {
  const lines: string[] = [],
    sent = new Map<string, Ref>();
  let left = answer ? 120000 : 85000;
  for (const p of pages) {
    if (p.state !== "READ") continue;
    let room = answer ? 20000 : 7000;
    const part: string[] = [];
    for (const sentence of p.sentences.slice(0, answer ? 400 : 55)) {
      if (sentence.length > room) break;
      room -= sentence.length;
      part.push(sentence);
    }
    const size = part.join("").length;
    if (size > left || !part.length) continue;
    left -= size;
    lines.push(
      "SOURCE " +
        p.id +
        ": " +
        p.publisher +
        (p.origin === "OFFICIAL" ? " (official record)" : "") +
        ", published " +
        p.published +
        ". " +
        p.title,
    );
    part.forEach((line, i) => {
      const key = p.id + "." + i;
      sent.set(key, { source: p.id, sentence: i });
      lines.push(key + " " + line);
    });
  }
  const ids = distinct([...sent.values()].map((r) => r.source));
  function refs(values: string[]) {
    return distinct(values.map((v) => sent.get(v.trim().replace(/^\[|\]$/g, ""))))
      .filter((r): r is Ref => !!r && s.sources.some((p) => p.id === r.source && p.state === "READ"))
      .slice(0, 4);
  }
  return { lines: [...listed(s), ...lines], evidence: lines, ids, refs };
}
type Corpus = ReturnType<typeof corpus>;

export function group(s: Story, c: Corpus, reply: Replies["group"], review: Replies["relate"], now: number) {
  const excluded = new Set([...reply.offTopic, ...review.offTopic]);
  for (const p of s.sources.filter((p) => c.ids.includes(p.id))) {
    p.grouped = true;
    if (excluded.has(p.id) && p.origin !== "SAVED" && p.origin !== "PASTED") {
      p.state = "OFF_TOPIC";
      p.reason = "About something else.";
    }
  }
  const previous = s.events
    .filter((e) => !e.planned && !e.context)
    .map((e) => e.date)
    .sort()
    .at(-1);
  const first = !s.headline && !s.events.some((e) => !e.context);
  const headlineRefs = c.refs(review.headlineRefs);
  const summaryRefs = c.refs(reply.summaryRefs);
  let publish = false;
  for (const [index, item] of reply.events.slice(0, 16).entries()) {
    const check = review.events.find((r) => r.event === index + 1);
    if (!check || check.relevance === "unrelated") continue;
    const refs = c.refs(item.refs),
      connection = c.refs(check.refs),
      explanation = brief(check.text, 500),
      title = brief(item.title, 90);
    // corpus.refs resolves every mention of a sentence to the same Ref object.
    if (!title || !explanation || !connection.some((r) => refs.includes(r))) continue;
    const context = check.relevance === "context";
    const given = item.stated ? validDay(item.date) : "";
    const when =
      given ||
      (item.planned
        ? ""
        : (refs
            .map((r) => s.sources.find((p) => p.id === r.source)!.published.slice(0, 10))
            .filter(Boolean)
            .sort()[0] ?? ""));
    const planned = item.planned || given > new Date(now).toISOString().slice(0, 10);
    const old = s.events.find((e) => e.id === item.existing);
    if (old && context && !old.context) continue;
    const end = given && validDay(item.end) > given ? item.end : undefined;
    const combined = old
      ? [...old.refs, ...refs]
          .filter((r, i, a) => a.findIndex((t) => t.source === r.source && t.sentence === r.sentence) === i)
          .slice(0, 8)
      : refs;
    if (old && !(old.planned && !planned)) {
      old.refs = combined;
      if (!old.stated && (given || (!old.planned && when && (!old.date || when < old.date)))) {
        old.date = when;
        old.stated = !!given;
        old.end = end;
      }
      continue;
    }
    const value = event.parse({
      id: old?.id ?? s.nextId++,
      date: when,
      end,
      stated: !!given,
      planned,
      context,
      title,
      text: brief(item.text, 260),
      refs: combined,
      relation: { text: explanation, refs: connection },
      relatedAt: now,
      addedAt: now,
    });
    if (old) Object.assign(old, value);
    else s.events.push(value);
    if (context) continue;
    s.newsAt = now;
    // Both texts must be supported by the same advancing event. A separate
    // development in this batch cannot authorize a headline about a side story.
    if (
      (first || (!planned && when && when >= (previous ?? ""))) &&
      headlineRefs.some((r) => refs.includes(r)) &&
      summaryRefs.some((r) => refs.includes(r))
    )
      publish = true;
  }
  if (publish && reply.headline.trim() && reply.summary.trim()) {
    s.headline = brief(reply.headline, 110);
    s.summary = { text: brief(reply.summary, 420), refs: summaryRefs };
    s.headlineReviewed = true;
  }
  for (const x of reply.conflicts.slice(0, 4)) {
    const [firstRef] = c.refs([x.firstRef]),
      [secondRef] = c.refs([x.secondRef]);
    if (
      firstRef &&
      secondRef &&
      firstRef.source !== secondRef.source &&
      x.first &&
      x.second &&
      s.conflicts.length < 6 &&
      !s.conflicts.some((old) => old.about === x.about)
    )
      s.conflicts.push({
        about: brief(x.about, 120),
        first: brief(x.first, 60),
        second: brief(x.second, 60),
        note: brief(x.note, 200),
        firstRef,
        secondRef,
      });
  }
}

function position(s: Story, p: { existing: number; name: string; summary: string }, now: number) {
  const known = s.positions.find((v) => v.id === p.existing);
  if (known) return known.id;
  if (s.positions.length >= 3 || !p.name.trim()) return;
  const id = s.nextId++;
  s.positions.push({ id, name: brief(p.name, 80), summary: brief(p.summary, 240), addedAt: now });
  return id;
}
export function positions(s: Story, c: Corpus, reply: Replies["positions"], now: number) {
  const ids = new Map(reply.positions.slice(0, 6).map((p) => [p.key, position(s, p, now)]));
  for (const a of reply.sayings.slice(0, 14)) {
    const [ref] = c.refs([a.ref]),
      pos = ids.get(a.position);
    if (!pos || !ref || s.sayings.some((v) => v.ref.source === ref.source && v.ref.sentence === ref.sentence))
      continue;
    const page = s.sources.find((p) => p.id === ref.source)!;
    const words = (v: string) => v.toLowerCase().match(/[\p{L}\p{N}]+/gu) ?? [];
    const name = words(a.speaker.split(",")[0]!),
      available = new Set(words(page.sentences.join(" ")));
    const speaker =
      name.length && name.every((w) => available.has(w)) ? brief(a.speaker, 100) : page.publisher;
    s.sayings.push({
      id: s.nextId++,
      position: pos,
      ref,
      speaker,
      addedAt: now,
      event: s.events.find((e) => e.id === a.event)?.id,
      moved: false,
    });
    s.newsAt = now;
  }
  for (const key of ["agreed", "open"] as const)
    for (const n of reply[key]) {
      const refs = c.refs(n.refs);
      if (refs.length && n.text && s[key].length < 4) s[key].push({ text: brief(n.text, 300), refs });
    }
  s.question ||= brief(reply.question, 160);
  for (const p of s.sources) if (c.ids.includes(p.id)) p.placed = true;
}

export async function comments(s: Story, ask: Ask, signal: AbortSignal) {
  const items = s.threads
    .flatMap((h) => h.comments.filter((c) => !h.sorted.includes(c.id)).map((c) => ({ h, c })))
    .slice(0, 60);
  if (!items.length) return;
  const result = await ask(
    "comments",
    wrap([...listed(s), ...items.map(({ c }, i) => i + 1 + " " + c.text)]),
    signal,
    s.topic?.language,
  );
  const used = new Set<number>();
  for (const row of result.positions.slice(0, 6)) {
    const indices = distinct(row.comments).filter((n) => items[n - 1] && !used.has(n));
    if (!indices.length || (!row.existing && new Set(indices.map((n) => items[n - 1]!.c.author)).size < 3))
      continue;
    if (row.existing && !s.positions.some((p) => p.id === row.existing)) continue;
    const id = position(s, row, Date.now());
    if (!id) continue;
    for (const h of s.threads) {
      const numbers = indices.filter((n) => items[n - 1]!.h === h);
      if (!numbers.length) continue;
      numbers.forEach((n) => used.add(n));
      s.talk.push({
        position: id,
        thread: h.id,
        comments: numbers.map((n) => items[n - 1]!.c.id),
        example: items[(numbers.includes(row.example) ? row.example : numbers[0]!) - 1]!.c.id,
        event: s.events.find((e) => e.id === row.event)?.id,
        addedAt: Date.now(),
      });
      s.newsAt = Date.now();
    }
  }
  s.question ||= brief(result.question, 160);
  for (const { h, c } of items) h.sorted.push(c.id);
}

type Claim = {
  text: string;
  refs: Ref[];
  dated: Ref[];
  passing: number[];
  judged?: Ref[];
  query?: string;
};
export async function quotes(
  s: Story,
  claims: Claim[],
  ask: Ask,
  signal: AbortSignal,
  language = s.topic?.searchLanguage,
) {
  if (!claims.length) return;
  const lines = ["Story: " + s.topic?.name];
  claims.forEach((claim, i) => {
    lines.push("ITEM " + (i + 1) + ": " + claim.text);
    claim.refs.forEach((r, j) => {
      const p = s.sources.find((p) => p.id === r.source && p.state === "READ");
      if (p)
        lines.push(
          j +
            1 +
            " (source " +
            r.source +
            ", article " +
            p.title +
            "): " +
            p.sentences[r.sentence]?.slice(0, 700),
        );
    });
  });
  const result = await ask("quotes", wrap(lines), signal, language);
  for (const row of result.items) {
    const item = claims[row.item - 1];
    if (!item) continue;
    const states = distinct(row.states.map((i) => item.refs[i - 1]).filter((r): r is Ref => !!r));
    item.dated = states.length
      ? distinct(row.dates.map((i) => item.refs[i - 1]).filter((r): r is Ref => !!r && !states.includes(r)))
      : [];
    item.refs = [
      ...states,
      ...item.refs.filter((r) => !states.includes(r) && !item.dated.includes(r)),
      ...item.dated,
    ];
    item.passing = distinct(row.passing.filter((id) => item.refs.some((r) => r.source === id)));
    if (item.judged) {
      item.judged = [...item.refs];
      item.query = brief(row.query, 120);
    }
  }
}

// Only a short public keyword phrase can cross the search-provider boundary. Anything that looks
// private rejects the whole phrase. Other stray punctuation is dropped, so that it cannot hide a
// private part or cost the reader a search for "Python 3.15" or "U.S. tariffs".
export function publicQuery(raw: string, asked: string) {
  const value = raw.normalize("NFKC");
  // Email addresses, handles, links and host names. A plain name such as Booking.com is allowed.
  if (/@|:\/\/|\bwww\.|\.\p{L}{2,}\/|[\p{L}\d-]+\.[\p{L}\d-]+\.\p{L}{2,}/iu.test(value)) return;
  if (/[\p{L}\d+/=_-]{30}/u.test(value)) return; // Keys and tokens.
  const query = value
    .replace(/[^\p{L}\p{M}\p{N}\p{Sc} &'’().,/+#%-]/gu, " ")
    .replace(/\s+/g, " ")
    .trim();
  // Phone, card and account numbers, however they are spaced. Years and amounts like 1,000,000 are fine.
  // Check the cleaned phrase, because cleaning can turn an unusual separator into a space.
  if (/\p{Nd}(?:[^\p{L}\p{Nd},]*\p{Nd}){6}/u.test(query.replace(/\b(?:19|20)\d\d\b/g, "y"))) return;
  if (query.length < 4 || query.length > 120 || !/\p{L}/u.test(query)) return;
  const words = (v: string) =>
    (
      v
        .normalize("NFKC")
        .toLowerCase()
        .match(/[\p{L}\p{M}\p{N}]+/gu) ?? []
    ).join(" ");
  return words(query) === words(asked) ? undefined : query;
}

export async function answer(s: Story, q: Story["asked"][number], ask: Ask, signal: AbortSignal) {
  const read = s.sources.filter((p) => p.state === "READ");
  const pages = read.some((p) => p.grouped) ? read.filter((p) => p.grouped) : read;
  const earlier = s.asked.slice(0, s.asked.indexOf(q)).slice(-3);
  const words = new Set((q.text + " " + (earlier.at(-1)?.text ?? "")).toLowerCase().match(/\p{L}{4,}/gu));
  const score = (str: string) =>
    distinct(str.toLowerCase().match(/\p{L}{4,}/gu) ?? []).filter((w) => words.has(w)).length;
  const rank = (p: Source) => score(p.title + " " + p.sentences.join(" "));
  const c = corpus(
    s,
    pages.sort((a, b) => rank(b) - rank(a)),
    true,
  );
  const replies = s.threads
    .flatMap((h) =>
      h.comments.map((item) => ({ thread: h.id, comment: item.id, text: item.text, likes: item.likes })),
    )
    .sort((a, b) => score(b.text) - score(a.text) || b.likes - a.likes)
    .slice(0, 60);
  for (const prior of earlier)
    c.lines.push(
      "Q: " +
        prior.text +
        " A: " +
        prior.points
          .filter((p) =>
            p.refs.every((r) => read.some((page) => page.id === r.source && page.sentences[r.sentence])),
          )
          .map((p) => p.text)
          .concat(prior.web?.points.map((p) => p.text) ?? [])
          .join(" "),
    );
  replies.forEach((r, i) => c.lines.push("c" + (i + 1) + " " + r.text.slice(0, 420)));
  c.lines.push("Question date: " + new Date(q.askedAt).toISOString().slice(0, 10));
  const mode = q.allowWeb ? "Story mode, search allowed." : "Story mode, no search.";
  const reply = await ask(
    "answer",
    mode + "\n" + wrap(c.lines) + "\nThe reader's question: " + data(q.text),
    signal,
  );
  const points: typeof q.points = [];
  for (const item of reply.points.slice(0, 4)) {
    const refs = c.refs(item.refs).slice(0, 3);
    const comments = refs.length
      ? []
      : distinct(item.refs)
          .flatMap((v) => {
            const r = replies[Number(/^\[?c(\d+)\]?$/.exec(v)?.[1]) - 1];
            return r ? [{ thread: r.thread, comment: r.comment }] : [];
          })
          .slice(0, 3);
    if (item.text && (refs.length || comments.length))
      points.push({ text: brief(item.text, 420), refs, comments, dated: [], passing: [] });
  }
  if (!points.length && !reply.missing) throw new ProviderError("The answer had no supported statements.");
  q.points = points;
  q.missing = brief(reply.missing, 160);
  q.read = c.ids;
  q.known = pages.map((p) => p.id);
  q.problem = "";
  q.web = undefined;
  if (!q.allowWeb || !q.missing) return;
  return publicQuery(reply.query, q.text);
}

export async function supplement(
  s: Story,
  q: Story["asked"][number],
  pages: Source[],
  query: string,
  ask: Ask,
  signal: AbortSignal,
) {
  const c = corpus(s, pages, true);
  if (!c.ids.length) return;
  c.lines.push(
    "Search terms: " + query,
    "Already answered: " + q.points.map((p) => p.text).join(" "),
    "Gap: " + q.missing,
  );
  const reply = await ask(
    "answer",
    "Web supplement mode.\n" + wrap(c.lines) + "\nThe reader's question: " + data(q.text),
    signal,
  );
  const points: NonNullable<typeof q.web>["points"] = [];
  for (const item of reply.points.slice(0, 4)) {
    const text = brief(item.text, 420);
    const refs = c.refs(item.refs);
    if (!text || !refs.length || refs.length > 3 || refs.length !== distinct(item.refs).length) continue;
    if ([...q.points, ...points].some((p) => p.text === text)) continue;
    const passages = refs.map(({ source, sentence }) => {
      const page = pages.find((p) => p.id === source)!;
      return {
        url: page.url,
        publisher: page.publisher,
        title: page.title,
        date: page.published,
        quote: page.sentences[sentence]!,
        before: page.sentences[sentence - 1]?.slice(-500) ?? "",
        after: page.sentences[sentence + 1]?.slice(0, 500) ?? "",
      };
    });
    points.push({ text, passages });
  }
  if (!points.length) return;
  q.web = { status: "found", points };
  // If we dropped a claim, its part of the gap may still be unanswered.
  if (points.length === reply.points.length) q.missing = brief(reply.missing, 160);
}
