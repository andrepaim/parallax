import { getDomain } from "tldts";
import type { Job, Note, Ref, Source, Story, Talk, Thread } from "./model.js";

const labels = {
  ARTICLE: "Article",
  TEXT: "Pasted text",
  X: "X",
  REDDIT: "Reddit",
  HACKER_NEWS: "Hacker News",
};
const same = (a: Ref, b: Ref) => a.source === b.source && a.sentence === b.sentence;
const present = <T>(value: T | undefined): value is T => value !== undefined;

export function pageKey(value: string) {
  const url = URL.parse(value);
  if (!url) return value;
  return (
    url.hostname.replace(/^www\./, "").replace(/^amp\./, "") +
    url.pathname
      .replace(/\/+$/, "")
      .replace(/\/amp$/, "")
      .replace(/\.amp$/, "") +
    url.search
  );
}

function origin(seed: Story["seed"]) {
  if (seed.site === "TEXT") return "From text you pasted";
  if (seed.site === "ARTICLE") {
    const host = URL.parse(seed.url)?.hostname;
    const domain = host ? (getDomain(host, { allowPrivateDomains: true }) ?? host) : seed.author;
    return "From an article in " + (domain === "bbc.co.uk" ? "bbc.com" : domain);
  }
  return seed.author ? `From a post by ${seed.author} on ${labels[seed.site]}` : "From " + labels[seed.site];
}

function reading(s: Source) {
  return {
    title: s.title || s.url,
    url: s.url,
    publisher: s.publisher,
    date: s.published,
    official: s.origin === "OFFICIAL",
    found: false,
  };
}

function comment(thread: Thread, id: string) {
  const item = thread.comments.find((c) => c.id === id);
  if (!item) return;
  let url = thread.url;
  if (thread.site === "HACKER_NEWS") url = "https://news.ycombinator.com/item?id=" + id;
  if (thread.site === "X") url = "https://x.com/i/status/" + id;
  return {
    title: thread.title,
    url,
    publisher: labels[thread.site],
    date: item.posted,
    before: "",
    quote: item.text,
    after: "",
    dated: false,
    passing: false,
  };
}

function stems(text: string) {
  const words =
    text
      .normalize("NFD")
      .replace(/\p{M}+/gu, "")
      .replace(/['’]s\b/g, "")
      .match(/[\p{L}\p{N}]+/gu) ?? [];
  return new Set(words.filter((w) => w.length > 3).map((w) => w.toLowerCase().slice(0, 6)));
}

// The stored source sentence is authoritative. Missing or restricted text
// cannot supply a quotation, even if an old answer still refers to it.
export function project(story: Story) {
  const { seed, events, sources, threads } = story;
  const usable = sources.filter((s) => s.state === "READ");
  const source = (ref: Ref) => usable.find((s) => s.id === ref.source);
  const supports = (ref: Ref) => source(ref)?.sentences[ref.sentence] !== undefined;
  const isNew = (at: number) => story.builtAt > 0 && at > Math.max(story.builtAt, story.seenAt);
  const fresh =
    events.filter((e) => isNew(e.addedAt)).length +
    story.sayings.filter((s) => isNew(s.addedAt) && supports(s.ref)).length +
    story.talk.filter((t) => isNew(t.addedAt)).length;
  const headline =
    story.headline ||
    (story.topic?.name ?? (seed.title || seed.sentences.join(" ").slice(0, 140))) ||
    seed.url;
  const base = {
    id: story.id,
    headline,
    savedAt: story.savedAt,
    doing: "",
    problem: story.problem,
    needsText: story.needsText,
    following: story.following,
    fresh,
    waiting: sources.filter((s) => s.state === "WAITING").length,
  };

  function passage(ref: Ref, flags?: { dated: Ref[]; passing: number[] }) {
    const s = source(ref);
    const i = ref.sentence;
    if (!s || s.sentences[i] === undefined) return;
    return {
      source: s.id,
      title: s.title,
      url: s.url,
      publisher: s.publisher,
      date: s.published,
      before: s.sentences[i - 1] ?? "",
      quote: s.sentences[i],
      after: s.sentences[i + 1] ?? "",
      dated: flags?.dated.some((r) => same(r, ref)) ?? false,
      passing: flags?.passing.includes(ref.source) ?? false,
    };
  }

  function note(n: Note) {
    const passages = n.refs.map((r) => passage(r)).filter(present);
    if (passages.length) return { text: n.text, passages };
  }

  function clearest(text: string, refs: Ref[]) {
    if (refs.length < 2) return refs;
    const words = stems(text);
    const scores = refs.map(
      (r) => [...stems(source(r)?.sentences[r.sentence] ?? "")].filter((w) => words.has(w)).length,
    );
    const best = Math.max(...scores);
    const index = scores.indexOf(best);
    if (best < 2 || best < 2 * scores[0]!) return refs;
    return [refs[index]!, ...refs.filter((_, i) => i !== index)];
  }

  function people(talk: Talk[]) {
    const authors = new Set<string>();
    for (const t of talk) {
      const thread = threads.find((h) => h.id === t.thread);
      for (const c of thread?.comments ?? []) {
        if (t.comments.includes(c.id)) authors.add(t.thread.split("-")[0] + ":" + c.author);
      }
    }
    return authors.size;
  }

  function discussion(t: Talk) {
    const thread = threads.find((h) => h.id === t.thread);
    if (!thread) return;
    const example = comment(thread, t.example);
    if (example)
      return {
        id: -1,
        position: t.position,
        passage: example,
        by: "Commenter on " + labels[thread.site],
        count: people([t]),
        site: labels[thread.site],
        at: t.addedAt,
      };
  }

  const groups = story.positions.map((position) => {
    const said = story.sayings.filter((s) => s.position === position.id && supports(s.ref));
    const talk = story.talk.filter((t) => t.position === position.id);
    const holders = new Map<string, string>();
    for (const s of said) {
      const key = s.speaker.split(",")[0]!.toLowerCase();
      if (!holders.has(key)) holders.set(key, s.speaker);
    }
    const quotes = said.map((s) => ({
      id: s.id,
      position: s.position,
      passage: passage(s.ref),
      by: s.speaker,
      count: 1,
      at: s.addedAt,
    }));
    return {
      id: position.id,
      name: position.name,
      summary: position.summary,
      sources: new Set(said.map((s) => s.ref.source)).size,
      comments: people(talk),
      holders: [...holders.values()].slice(0, 3).join("; "),
      sayings: [...quotes, ...talk.map(discussion).filter(present)],
    };
  });
  const positions = groups.filter((p) => p.sources + p.comments > 0).length >= 2 ? groups : [];

  const saved = events
    .filter((e) => seed.published && e.date && !e.planned && e.date <= seed.published.slice(0, 10))
    .sort((a, b) => b.date.localeCompare(a.date))[0]?.id;
  function timeline() {
    if (!events.length) {
      return usable
        .filter((s) => s.published)
        .map((s) => ({
          id: s.id,
          date: s.published.slice(0, 10),
          stated: false,
          planned: false,
          title: s.title,
          text: s.publisher,
          at: s.addedAt,
          saved: false,
          sayings: [],
          passages: [passage({ source: s.id, sentence: 0 })].filter(present),
          read: [reading(s)],
          looked: false,
          related: false,
        }))
        .sort((a, b) => b.date.localeCompare(a.date));
    }
    const shown = positions.flatMap((p) => p.sayings);
    const dateKey = (e: Story["events"][number]) => e.date || (e.planned ? "9999" : "0");
    return [...events]
      .sort((a, b) => dateKey(b).localeCompare(dateKey(a)) || b.id - a.id)
      .map((e) => {
        const quotes = shown.filter(
          (s) => s.id >= 0 && story.sayings.find((q) => q.id === s.id)?.event === e.id,
        );
        const talk = story.talk.filter((t) => t.event === e.id && positions.some((p) => p.id === t.position));
        const refs = e.judged.length ? e.refs : clearest(e.title + " " + e.text, e.refs);
        const articles = e.refs
          .filter((r) => supports(r) && !e.passing.includes(r.source))
          .map((r) => reading(source(r)!));
        const seen = new Set<string>();
        const read = [
          ...articles,
          ...e.found.map(({ title, url, publisher, date, official, found }) => ({
            title,
            url,
            publisher,
            date,
            official,
            found,
          })),
        ]
          .filter((a) => {
            const key = pageKey(a.url);
            if (seen.has(key)) return false;
            seen.add(key);
            return true;
          })
          .sort((a, b) => Number(b.official) - Number(a.official))
          .slice(0, 5);
        return {
          id: e.id,
          date: e.date,
          end: e.end ?? undefined,
          stated: e.stated,
          planned: e.planned,
          title: e.title,
          text: e.text,
          at: e.addedAt,
          saved: e.id === saved,
          sayings: [...quotes, ...talk.map(discussion).filter(present)],
          passages: refs.map((r) => passage(r, e)).filter(present),
          read,
          looked: e.lookedAt > 0,
          relation: e.relation?.refs.every(supports) ? note(e.relation) : undefined,
          related: e.relatedAt > 0,
        };
      });
  }

  function answer(q: Story["asked"][number]) {
    const points = q.points
      .filter((p) => p.refs.every(supports))
      .map((p) => {
        const quotes = p.refs.filter((r) => !p.dated.some((d) => same(r, d)));
        const passages = [...clearest(p.text, quotes), ...p.dated].map((r) => passage(r, p));
        const comments = p.comments.map((c) => {
          const thread = threads.find((h) => h.id === c.thread);
          return thread && comment(thread, c.comment);
        });
        return {
          text: p.text,
          discussion: !p.refs.length,
          passages: [...passages, ...comments].filter(present),
        };
      })
      .filter((p) => p.passages.length);
    const web =
      q.web?.points
        .filter((p) => p.passages.length)
        .map((p) => ({
          text: p.text,
          discussion: false,
          web: true,
          passages: p.passages.map((passage) => ({ ...passage, dated: false, passing: false })),
        })) ?? [];
    return {
      id: q.id,
      text: q.text,
      waiting: q.askedAt > q.answeredAt && !q.problem,
      answeredAt: q.answeredAt,
      points: [...points, ...web],
      ...(q.web ? { webStatus: q.web.status } : {}),
      missing: q.missing,
      problem: q.problem,
      read: new Set(q.read).size,
      newer: q.answeredAt ? usable.filter((s) => !q.known.includes(s.id)).length : 0,
    };
  }

  return {
    row() {
      const items = timeline();
      return {
        ...base,
        origin: origin(seed),
        site: labels[seed.site],
        marks: items
          .filter((e) => e.date)
          .map((e) => ({ date: e.date, new: isNew(e.at), planned: e.planned })),
        split: positions.map((p) => p.sources),
        seenAt: Math.max(story.seenAt, story.builtAt),
        sources: usable.length,
        events: items.length,
        newsAt: story.newsAt,
      };
    },
    view(job: Job | undefined, at: number) {
      return {
        ...base,
        summary: story.summary ? note(story.summary) : undefined,
        seed: {
          site: labels[seed.site],
          social: !["ARTICLE", "TEXT"].includes(seed.site),
          url: seed.url,
          title: seed.title,
          author: seed.author,
          published: seed.published,
          text: seed.site === "ARTICLE" ? seed.title : seed.sentences.join(" ").slice(0, 700),
          pasted: seed.pasted,
        },
        stage: job?.step ?? "",
        checkedAt: story.checkedAt,
        nextCheck: job?.runAt,
        seenAt: story.seenAt,
        builtAt: story.builtAt,
        provisional: !events.length,
        events: timeline(),
        question: story.question,
        positions,
        agreed: story.agreed.map(note).filter(present),
        open: story.open.map(note).filter(present),
        conflicts: story.conflicts.flatMap((c) => {
          const firstPassage = passage(c.firstRef),
            secondPassage = passage(c.secondRef);
          return firstPassage && secondPassage
            ? [
                {
                  about: c.about,
                  first: c.first,
                  firstPassage,
                  second: c.second,
                  secondPassage,
                  note: c.note,
                },
              ]
            : [];
        }),
        sources: sources.map((s) => ({
          id: s.id,
          title: s.title,
          url: s.url,
          publisher: s.publisher,
          date: s.published,
          state: s.state,
          reason: s.reason,
          origin: s.origin,
        })),
        threads: threads
          .filter((h) => h.comments.length)
          .map((h) => ({
            title: h.title,
            url: h.url,
            site: labels[h.site],
            read: h.comments.length,
            total: h.total,
          })),
        asked: story.asked.map(answer),
        at,
      };
    },
  };
}
