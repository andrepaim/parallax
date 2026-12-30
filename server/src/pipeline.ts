import { answer, comments, corpus, group, original, positions, quotes, supplement, wrap } from "./analysis.js";
import type { Ask } from "./codex.js";
import { articleUrl, classify, publisher } from "./links.js";
import type { Job, Story, Source } from "./model.js";
import { candidates, date, Readers } from "./readers.js";
import { day, Limit } from "./store.js";
import { NeedsText, ProviderError, type Processor } from "./worker.js";

export class Pipeline implements Processor {
  private reading = new Set<string>();
  private queue = new Set<() => void>();
  constructor(
    private readers: Pick<Readers, "open" | "search" | "page" | "discuss">,
    private ask: Ask,
    private clock = Date.now,
    // Time to search the web and read pages for one question. The AI has its own limits.
    private lookup = 40000,
  ) {}
  async answer(s: Story, q: Story["asked"][number], signal: AbortSignal, publish = () => true) {
    const query = await answer(s, q, this.ask, signal);
    if (!query) return;
    q.web = { status: "searching", points: [] };
    if (!publish()) return;
    const deadline = AbortSignal.any([signal, AbortSignal.timeout(this.lookup)]);
    try {
      deadline.throwIfAborted();
      const locale = s.topic ?? { searchLanguage: "en", country: "US" };
      const hits = await this.readers.search(locale, query, false, deadline);
      // Reuse the reader's URL, duplicate, publisher and concurrency checks on a
      // private copy. A parallel refresh can keep allocating real story IDs.
      const scratch = { ...s, sources: [...s.sources] };
      candidates(scratch, hits, "WEB", 3);
      const pages = scratch.sources.slice(s.sources.length);
      await Promise.all(pages.map((page) => this.read(scratch, page, deadline)));
      // A slow site ends the reading, but must not discard the pages already read.
      signal.throwIfAborted();
      const read = pages.filter((p) => p.state === "READ" && articleUrl(p.url));
      q.web.status =
        pages.length && !read.length && pages.some((p) => p.state !== "COPY") ? "unavailable" : "empty";
      // Like the first answer, this may have to wait for another AI call to finish.
      if (read.length) await supplement(scratch, q, read, query, this.ask, signal);
    } catch {
      signal.throwIfAborted();
      q.web = { status: "unavailable", points: [] };
    }
  }
  async checkAnswer(s: Story, q: Story["asked"][number], signal: AbortSignal) {
    await quotes(s, q.points, this.ask, signal, "en");
  }
  private async read(s: Story, p: Source, deadline: AbortSignal) {
    const domain = p.publisher;
    while (this.reading.has(domain) || this.reading.size >= 8) {
      if (deadline.aborted) return;
      await new Promise<void>((resolve) => {
        const next = () => {
          this.queue.delete(next);
          deadline.removeEventListener("abort", next);
          resolve();
        };
        this.queue.add(next);
        deadline.addEventListener("abort", next, { once: true });
      });
    }
    if (deadline.aborted) return;
    this.reading.add(domain);
    try {
      const result = await this.readers.page(p.url, AbortSignal.any([deadline, AbortSignal.timeout(28000)]));
      Object.assign(p, result, {
        state: "READ",
        addedAt: this.clock(),
        published: result.published || p.published,
      });
      const topic = s.topic;
      if (p.origin === "SEARCH" && topic?.names.length) {
        const content = (p.title + " " + p.sentences.join(" ")).toLowerCase();
        const words = new Set(
          [topic.name, ...topic.queries, ...topic.names]
            .join(" ")
            .toLowerCase()
            .match(/\p{L}{4,}/gu),
        );
        const shared = [...new Set(p.title.toLowerCase().match(/\p{L}{4,}/gu))].filter((w) => words.has(w));
        if (shared.length < 2 && !topic.names.some((n) => content.includes(n.toLowerCase()))) {
          p.state = "OFF_TOPIC";
          p.reason = "About something else.";
        }
      }
      classify(s, p);
    } catch (e) {
      if (deadline.aborted) return;
      if (e instanceof Limit) {
        s.pagesAt = Math.max(s.pagesAt, e.retryAt);
        return;
      }
      p.state = e instanceof NeedsText ? "LIMITED" : "FAILED";
      p.reason = e instanceof NeedsText ? e.message : "The page could not be read.";
    } finally {
      this.reading.delete(domain);
      for (const next of this.queue) next();
    }
  }
  private async explain(s: Story, signal: AbortSignal) {
    const topic = s.topic;
    if (!topic) return;
    const judge = s.events
      .filter(
        (e) =>
          e.refs.length !== e.judged.length ||
          e.refs.some((r) => !e.judged.some((j) => j.source === r.source && j.sentence === r.sentence)),
      )
      .slice(0, 30);
    await quotes(s, judge, this.ask, signal);
    const needs = s.events
      .filter((e) => !e.lookedAt && e.refs.length && e.refs.every((r) => e.passing.includes(r.source)))
      .slice(0, 5);
    for (const e of needs) {
      const hits = await this.readers.search(topic, e.query || e.title, false, signal);
      const pages = hits
        .flatMap((h) => {
          const url = articleUrl(h.url);
          return url && h.title
            ? [{ url, title: h.title.slice(0, 300), date: date(h.date), publisher: publisher(url) }]
            : [];
        })
        .slice(0, 10);
      if (pages.length) {
        const input = wrap([
          "ITEM 1: " + e.title + " " + e.text,
          ...pages.map((p, i) => i + 1 + " " + p.title + " " + p.publisher + " " + p.date),
        ]);
        const row = (await this.ask("links", input, signal)).items.find((r) => r.item === 1);
        if (row)
          e.found = row.links
            .flatMap((i) =>
              pages[i - 1] ? [{ ...pages[i - 1]!, found: true, official: row.official.includes(i) }] : [],
            )
            .slice(0, 3);
      }
      e.lookedAt = this.clock();
    }
  }
  async step(
    step: Job["step"],
    s: Story,
    signal: AbortSignal,
    publish: (page: Source) => void,
  ): Promise<Job["step"]> {
    const now = this.clock(),
      topic = s.topic,
      update = s.builtAt > 0;
    switch (step) {
      case "OPEN":
        await this.readers.open(s, signal);
        return "NAME";
      case "NAME": {
        const t = await this.ask(
          "name",
          wrap([
            "Saved from: " + s.seed.site,
            "Published: " + s.seed.published,
            "Title: " + s.seed.title,
            "Text: " + s.seed.sentences.join(" ").slice(0, 3500),
            ...s.threads.flatMap((h) => h.comments.slice(0, 12).map((c) => c.text.slice(0, 240))),
          ]),
          signal,
        );
        const queries = [
          ...new Set(t.queries.map((q) => q.trim().slice(0, 120)).filter((q) => q.length > 3)),
        ].slice(0, 2);
        if (!queries.length || t.name.trim().length < 4)
          throw new ProviderError("The AI could not identify the story.");
        const code = (value: string, fallback: string) => (/^[a-z]{2}$/i.test(value) ? value : fallback);
        s.topic = {
          name: t.name.slice(0, 110),
          queries,
          names: t.names.filter((n) => n.length > 1).slice(0, 6),
          discussion: t.discussion.slice(0, 60),
          country: code(t.country, "US").toUpperCase(),
          language: code(t.language, "en").toLowerCase(),
          searchLanguage: code(t.searchLanguage, "en").toLowerCase(),
        };
        return "SEARCH";
      }
      case "SEARCH": {
        if (!topic?.queries.length) return "NAME";
        const after =
          update && s.coveredAt ? new Date(s.coveredAt - day).toISOString().slice(0, 10) : undefined;
        const calls = topic.queries.map((q) => this.readers.search(topic, q, true, signal, after));
        if (!update) calls.push(this.readers.search(topic, topic.queries[0]!, false, signal));
        const results = await Promise.allSettled(calls);
        const sets = results.flatMap((r) => (r.status === "fulfilled" ? [r.value] : []));
        if (!sets.length) throw results.find((r) => r.status === "rejected")!.reason;
        const hits = Array.from({ length: Math.max(...sets.map((a) => a.length)) }, (_, i) =>
          sets.flatMap((a) => a.slice(i, i + 1)),
        ).flat();
        candidates(s, hits, "SEARCH", update ? 6 : 14);
        s.checkedAt = now;
        if (sets.length === calls.length) s.coveredAt = now;
        return "READ";
      }
      case "READ":
      case "READ_MORE": {
        const first = step === "READ";
        if (!first) s.pagesAt = 0;
        const deadline = first ? AbortSignal.any([signal, AbortSignal.timeout(18000)]) : signal;
        const waiting = s.sources.filter((p) => p.state === "WAITING");
        const results = await Promise.allSettled(
          waiting.map(async (page) => {
            await this.read(s, page, deadline);
            if (page.state !== "WAITING") publish(page);
          }),
        );
        // Drain all callbacks before returning control of the story to the worker.
        for (const result of results) if (result.status === "rejected") throw result.reason;
        return first ? "GROUP" : "GROUP_MORE";
      }
      case "GROUP":
      case "GROUP_MORE": {
        const c = corpus(
          s,
          s.sources.filter((p) => !p.grouped),
        );
        const next = step === "GROUP" ? "POSITIONS" : "POSITIONS_MORE";
        // Check pre-upgrade headlines once, even on a refresh with no new pages.
        const legacy = !s.headlineReviewed && !!s.headline && !!topic?.name;
        if (!c.ids.length && !legacy) return next;
        const saved = original(s);
        const draft = c.ids.length
          ? await this.ask("group", wrap([...saved, ...c.lines]), signal, topic?.language)
          : undefined;
        // Review the exact batch before mutating the story. Previously listed
        // events can help deduplication but must not define what is relevant.
        const lines = [...saved, ...c.evidence];
        if (legacy)
          lines.push("Current headline: " + s.headline, "Current summary: " + (s.summary?.text ?? ""));
        const candidates = draft?.events.slice(0, 16) ?? [];
        if (draft) {
          lines.push(
            "Proposed headline: " + draft.headline,
            "Proposed summary: " + draft.summary + " [" + draft.summaryRefs.join(", ") + "]",
            ...candidates.map(
              (e, i) => "Candidate " + (i + 1) + ": " + e.title + ". " + e.text + " [" + e.refs.join(", ") + "]",
            ),
          );
        }
        const review = await this.ask("relate", wrap(lines), signal, topic?.language);
        if (candidates.some((_, i) => review.events.filter((r) => r.event === i + 1).length !== 1))
          throw new ProviderError("The AI did not finish checking how the events relate to this story.");
        if (legacy) {
          if (review.currentOffTopic) {
            s.headline = "";
            s.summary = undefined;
          }
          s.headlineReviewed = true;
        }
        if (!draft) return next;
        group(s, c, draft, review, this.clock());
        return step;
      }
      case "POSITIONS":
      case "POSITIONS_MORE": {
        const c = corpus(
          s,
          s.sources.filter((p) => !p.placed),
        );
        if (c.ids.length) {
          positions(s, c, await this.ask("positions", wrap(c.lines), signal, topic?.language), this.clock());
          return step;
        }
        await this.explain(s, signal).catch(() => signal.throwIfAborted());
        return step === "POSITIONS" ? "DISCUSS" : "DONE";
      }
      case "DISCUSS":
        await this.readers.discuss(s, signal);
        return "COMMENTS";
      case "COMMENTS":
        if (s.threads.some((h) => h.comments.some((c) => !h.sorted.includes(c.id)))) {
          await comments(s, this.ask, signal);
          return "COMMENTS";
        }
        return "EXTEND";
      case "EXTEND": {
        if (topic && (!s.searchedWebAt || (now - s.searchedWebAt > day && s.newsAt > s.searchedWebAt))) {
          try {
            const input =
              "News story: " +
              topic.name +
              "\nSearch phrases: " +
              topic.queries.join("; ") +
              "\nToday: " +
              new Date(now).toISOString().slice(0, 10);
            const { pages } = await this.ask("extend", input, signal);
            for (const official of [true, false])
              candidates(
                s,
                pages.filter((p) => p.official === official).map((p) => ({ ...p, date: "" })),
                official ? "OFFICIAL" : "WEB",
                4,
              );
            s.searchedWebAt = now;
          } catch (e) {
            if (e instanceof Limit) throw e;
            signal.throwIfAborted();
          }
        }
        return s.sources.some((p) => p.state === "WAITING") ? "READ_MORE" : "DONE";
      }
      case "DONE":
        return "DONE";
    }
  }
}
