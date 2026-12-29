import type { Story, Job, Source } from "./model.js";
import { nextCheck, waiting } from "./mutations.js";
import { Limit, type UserStore, type Task } from "./store.js";

export class NeedsText extends Error {}
export class ProviderError extends Error {}
export type Processor = {
  step(
    step: Job["step"],
    s: Story,
    signal: AbortSignal,
    publish: (page: Source) => void,
  ): Promise<Job["step"]>;
  checkAnswer?(s: Story, q: Story["asked"][number], signal: AbortSignal): Promise<void>;
  answer(s: Story, q: Story["asked"][number], signal: AbortSignal, publish: () => boolean): Promise<void>;
};

export class Worker {
  private active = new Map<string, { stop: AbortController; done: Promise<void> }>();
  private timer?: NodeJS.Timeout;
  private stopped = true;
  private desks: Runner[] = [];
  private nextQuestion = 0;
  private nextStory = 0;
  constructor(store: UserStore, work: Processor, changed: (id: string) => void) {
    this.add(store, work, changed);
  }
  add(store: UserStore, work: Processor, changed: (id: string) => void) {
    this.desks.push(new Runner(store, work, changed));
  }
  busy(id: string) {
    return this.active.has(id);
  }
  start() {
    this.stopped = false;
    this.wake();
  }
  wake() {
    clearTimeout(this.timer);
    if (!this.stopped) this.timer = setTimeout(() => this.pump(), 0);
  }
  cancel(id: string, question?: number) {
    if (question !== undefined) {
      this.active.get(id + "/" + question)?.stop.abort();
      return;
    }
    for (const [key, job] of this.active) if (key === id || key.startsWith(id + "/")) job.stop.abort();
  }
  async stop() {
    this.stopped = true;
    clearTimeout(this.timer);
    for (const job of this.active.values()) job.stop.abort();
    await Promise.allSettled([...this.active.values()].map((j) => j.done));
  }
  private launch(desk: Runner, key: string, id: string, run: (signal: AbortSignal) => Promise<void>) {
    const stop = new AbortController();
    const done = Promise.resolve()
      .then(() => run(stop.signal))
      .catch(() => {
        // A database failure must not turn into an unlimited loop of external calls.
        this.stopped = true;
        clearTimeout(this.timer);
        console.error("Desk worker stopped after a storage failure.");
      })
      .finally(() => {
        this.active.delete(key);
        desk.changed(id);
        this.wake();
      });
    this.active.set(key, { stop, done });
    desk.changed(id);
  }
  private pump() {
    if (this.stopped) return;
    let questions = [...this.active.keys()].filter((k) => k.includes("/")).length;
    let stories = this.active.size - questions;
    // Each lane starts with the desk after the last admission, even when
    // only one slot becomes free at a time. Story IDs are globally unique.
    const queues = this.desks.map((desk) => ({
      desk,
      questions: desk.store.pending(),
      jobs: desk.store.jobs(),
    }));
    let delay = 60000;
    const size = queues.length;
    for (let idle = 0; questions < 2 && idle < size;) {
      const { desk, questions: waiting } = queues[this.nextQuestion]!;
      this.nextQuestion = (this.nextQuestion + 1) % size;
      const next = waiting.find((q) => !this.active.has(q.id + "/" + q.question));
      if (!next) {
        idle++;
        continue;
      }
      idle = 0;
      questions++;
      const { id, question } = next;
      this.launch(desk, id + "/" + question, id, (signal) => desk.answer(id, question, signal));
    }
    for (let idle = 0; stories < 4 && idle < size;) {
      const { desk, jobs } = queues[this.nextStory]!;
      this.nextStory = (this.nextStory + 1) % size;
      const job = jobs.find((j) => !this.active.has(j.id));
      const now = desk.store.clock();
      if (!job || job.runAt > now) {
        if (job) delay = Math.min(delay, job.runAt - now);
        idle++;
        continue;
      }
      idle = 0;
      stories++;
      this.launch(desk, job.id, job.id, (signal) => desk.step(job, signal));
    }
    this.timer = setTimeout(() => this.pump(), delay);
  }
}

class Runner {
  constructor(
    readonly store: UserStore,
    private work: Processor,
    readonly changed: (id: string) => void,
  ) {}
  async answer(id: string, qid: number, signal: AbortSignal) {
    const s = this.store.get(id),
      q = s?.asked.find((item) => item.id === qid);
    if (!s || !q || !waiting(q) || signal.aborted) return;
    const save = () =>
      !signal.aborted &&
      this.store.transaction(() => {
        const current = this.store.get(id);
        const item = current?.asked.find((a) => a.id === qid);
        if (!current || !item || item.askedAt !== q.askedAt || !waiting(item)) return false;
        Object.assign(item, q);
        this.store.put(current);
        return true;
      });
    try {
      await this.work.answer(s, q, signal, () => {
        if (!save()) return false;
        this.changed(id);
        return true;
      });
      q.answeredAt = Math.max(this.store.clock(), q.askedAt);
    } catch (e) {
      q.problem =
        e instanceof Limit || e instanceof ProviderError ? e.message : "The answer failed. Try again.";
    }
    if (!save() || q.problem || !this.work.checkAnswer || !q.points.some((p) => p.refs.length)) return;
    // Publish first. A failed optional quote check must never lose a useful answer.
    this.changed(id);
    try {
      await this.work.checkAnswer(s, q, signal);
    } catch {
      return;
    }
    if (signal.aborted) return;
    this.store.transaction(() => {
      const current = this.store.get(id);
      const item = current?.asked.find((a) => a.id === qid);
      if (!current || !item || item.askedAt !== q.askedAt || item.answeredAt !== q.answeredAt) return;
      item.points = q.points;
      this.store.put(current);
    });
  }
  async step(job: Task, signal: AbortSignal) {
    const { id } = job;
    const s = this.store.get(id);
    if (!s || signal.aborted) return;
    let next: Job["step"] | undefined;
    let error: unknown;
    // Each completed page can contribute to the provisional timeline while other sites are still loading.
    // Keep the READ job in place so a restart will fetch only the remaining pages.
    const publish = (page: Source) => {
      if (signal.aborted) return;
      const saved = this.store.transaction(() => {
        const current = this.store.get(id);
        const pending = current?.sources.find((p) => p.id === page.id && p.state === "WAITING");
        if (!current || !pending) return false;
        Object.assign(pending, page);
        this.store.put(current);
        return true;
      });
      if (saved) this.changed(id);
    };
    try {
      if (job.step !== "DONE") next = await this.work.step(job.step, s, signal, publish);
    } catch (e) {
      error = e ?? new Error("Step failed");
    }
    if (signal.aborted) return;
    this.store.transaction(() => {
      const current = this.store.get(id);
      if (!current) return;
      const now = this.store.clock();
      if (error) {
        if (error instanceof NeedsText) {
          current.needsText = true;
          current.problem = error.message;
          current.problemCode = "needs_text";
          current.retryAt = 0;
          this.store.schedule(id);
        } else {
          const limited = error instanceof Limit;
          current.retryAt =
            error instanceof Limit
              ? Math.max(error.retryAt, now + 60000)
              : now + ([20000, 300000, 3600000][job.attempts] ?? 21600000);
          current.problemCode = limited ? "limit_reached" : "step_failed";
          current.problem =
            error instanceof Limit
              ? error.message + " This story continues at " + new Date(current.retryAt).toISOString() + "."
              : error instanceof ProviderError
                ? error.message
                : "The connection failed. Parallax will retry.";
          this.store.schedule(id, job.step, current.retryAt, job.attempts + (limited ? 0 : 1));
        }
        this.store.put(current);
        return;
      }
      // Reader actions and answers can commit while the worker waits on a provider.
      s.nextId = Math.max(s.nextId, current.nextId);
      s.asked = current.asked;
      s.seenAt = current.seenAt;
      s.following = current.following;
      for (const moved of current.sayings.filter((q) => q.moved)) {
        const q = s.sayings.find((item) => item.id === moved.id);
        if (q) {
          q.position = moved.position;
          q.moved = true;
        }
      }
      s.problem = "";
      s.problemCode = "";
      s.retryAt = 0;
      if (job.step === "DONE") {
        s.builtAt ||= now;
        s.checkedAt ||= now;
        if (s.pagesAt && s.sources.some((p) => p.state === "WAITING"))
          this.store.schedule(id, "READ_MORE", Math.max(now, s.pagesAt));
        else this.store.schedule(id, s.following ? "SEARCH" : undefined, nextCheck(s, now));
      } else this.store.schedule(id, next);
      this.store.put(s);
    });
  }
}
