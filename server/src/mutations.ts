import { randomUUID } from "node:crypto";
import { Problem } from "./http.js";
import { inputs, sentences, classify, publisher } from "./links.js";
import { source, storedStory, question, type Story } from "./model.js";
import { day, Store } from "./store.js";

export function nextCheck(s: Story, now: number) {
  return (
    now +
    (now - s.savedAt < 3 * day ? day / 4 : now - Math.max(s.newsAt, s.savedAt) > 14 * day ? 7 * day : day)
  );
}
const bad = () => new Problem(400, "invalid_input", "Check the submitted fields.");
const missing = () => new Problem(404, "story_not_found", "This story is no longer on the desk.");
function webPermission(value: unknown) {
  if (value !== undefined && typeof value !== "boolean") throw bad();
  return value === true;
}
type Input = Record<string, unknown>;
export class Mutations {
  constructor(
    private store: Store,
    private notify: (id: string, cancel?: "story" | number) => void,
    private busy = (_id: string) => false,
  ) {}
  save(data: Input) {
    if (typeof data.text !== "string") throw bad();
    const text = data.text.trim(),
      added: string[] = [];
    const { db, clock } = this.store;
    const result = this.store.once(data.requestId, ["save", text], () => ({
      saved: inputs(text).map(({ key, seed }) => {
        if (key) {
          const prior = db.prepare("SELECT id FROM story WHERE link=? AND deleted_at IS NULL").get(key);
          if (prior) return { id: String(prior.id), new: false };
          db.prepare("DELETE FROM story WHERE link=? AND deleted_at IS NOT NULL").run(key);
        }
        const id = randomUUID().slice(0, 8),
          now = clock();
        const story = storedStory.parse({ id, savedAt: now, seed });
        db.prepare("INSERT INTO story(id,link,saved_at,body) VALUES(?,?,?,?)").run(
          id,
          key,
          now,
          JSON.stringify(story),
        );
        this.store.schedule(id, "OPEN", now);
        added.push(id);
        return { id, new: true };
      }),
    }));
    for (const id of added) this.notify(id);
    return result;
  }
  settings(data: Input) {
    const parse = (v: unknown) => {
      if (
        (typeof v !== "string" && typeof v !== "number") ||
        !/^\d{1,4}$/.test(String(v)) ||
        Number(v) > 2000
      )
        throw new Problem(400, "invalid_limits", "Use a whole number from 0 to 2000.");
      return Number(v);
    };
    const value = { searches: parse(data.searches) };
    this.store.db.prepare("INSERT OR REPLACE INTO setting VALUES('limits',?)").run(JSON.stringify(value));
  }
  ask(id: string, data: Input) {
    if (typeof data.question !== "string") throw bad();
    const text = data.question.trim().replace(/\s+/g, " ");
    if (text.length < 3 || text.length > 500) throw bad();
    let changed = false;
    const allowWeb = webPermission(data.allowWeb);
    const key = ["ask", id, text];
    if (allowWeb) key.push("web");
    const result = this.store.once(data.requestId, key, () => {
      const s = this.store.get(id);
      if (!s) throw missing();
      if (!s.sources.some((p) => p.state === "READ") && !s.threads.some((h) => h.comments.length))
        throw new Problem(
          400,
          "no_sources",
          "Parallax hasn’t read anything on this story yet. Ask again in a moment.",
        );
      room(s);
      if (s.asked.length >= 50)
        s.asked.splice(
          s.asked.findIndex((q) => !waiting(q)),
          1,
        );
      const questionId = s.nextId++;
      s.asked.push(question.parse({ id: questionId, text, allowWeb, askedAt: this.store.clock() }));
      this.store.put(s);
      changed = true;
      return { storyId: id, questionId };
    });
    if (changed) this.notify(id);
    return result;
  }
  change(id: string, action: string, data: Input) {
    const store = this.store,
      now = store.clock();
    const changed = store.transaction(() => {
      if (
        action === "restore" &&
        !store.db.prepare("UPDATE story SET deleted_at=NULL WHERE id=? AND deleted_at IS NOT NULL").run(id)
          .changes &&
        !store.get(id)
      )
        throw missing();
      const s = store.get(id);
      if (!s) throw missing();
      switch (action) {
        case "delete":
          store.db.prepare("UPDATE story SET deleted_at=? WHERE id=?").run(now, id);
          return true;
        case "restore":
          return true;
        case "seen": {
          if (typeof data.at !== "number" || !Number.isSafeInteger(data.at)) throw bad();
          const seen = Math.min(now, data.at);
          if (seen <= s.seenAt) return false;
          s.seenAt = seen;
          break;
        }
        case "follow":
          if (typeof data.on !== "boolean") throw bad();
          s.following = data.on;
          if (s.builtAt && !this.busy(id))
            store.schedule(id, s.following ? "SEARCH" : undefined, Math.max(now, nextCheck(s, s.checkedAt)));
          break;
        case "move": {
          const q = s.sayings.find((q) => q.id === data.saying),
            p = s.positions.find((p) => p.id === data.position);
          if (!p || !q) throw bad();
          q.position = p.id;
          q.moved = true;
          break;
        }
        case "again": {
          const q = s.asked.find((q) => q.id === data.question);
          if (!q || waiting(q)) return false;
          room(s);
          q.allowWeb = webPermission(data.allowWeb);
          q.askedAt = Math.max(now, q.answeredAt + 1);
          q.problem = "";
          break;
        }
        case "forget":
          if (typeof data.question !== "number" || !s.asked.some((q) => q.id === data.question)) return false;
          s.asked = s.asked.filter((q) => q.id !== data.question);
          break;
        case "refresh": {
          if (this.busy(id)) return false;
          const job = store.jobs().find((j) => j.id === id);
          store.schedule(id, !s.builtAt && job ? job.step : s.topic ? "SEARCH" : "OPEN");
          s.problem = "";
          s.problemCode = "";
          s.retryAt = 0;
          break;
        }
        case "text": {
          if (typeof data.text !== "string" || !data.text.trim()) throw bad();
          const lines = sentences(data.text);
          if (data.source) {
            const p = s.sources.find((p) => p.id === data.source);
            if (!p || !["LIMITED", "FAILED"].includes(p.state)) throw bad();
            Object.assign(p, {
              sentences: lines,
              state: "READ",
              origin: "PASTED",
              reason: "",
              grouped: false,
              placed: false,
              addedAt: now,
            });
            classify(s, p);
            store.schedule(id, "GROUP");
          } else {
            if (!s.needsText) throw bad();
            s.seed.title ||= lines[0]!.slice(0, 160);
            s.seed.sentences = lines;
            s.seed.pasted = true;
            if (s.seed.site === "ARTICLE")
              s.sources.push(
                source.parse({
                  id: s.nextId++,
                  url: s.seed.url,
                  publisher: publisher(s.seed.url),
                  title: s.seed.title,
                  sentences: lines,
                  state: "READ",
                  origin: "PASTED",
                  addedAt: now,
                }),
              );
            s.needsText = false;
            store.schedule(id, "NAME");
          }
          s.problem = "";
          s.problemCode = "";
          s.retryAt = 0;
          break;
        }
        default:
          throw new Problem(404, "not_found", "Nothing here.");
      }
      store.put(s);
      return true;
    });
    if (changed)
      this.notify(
        id,
        action === "forget" && typeof data.question === "number"
          ? data.question
          : action === "delete" || action === "text"
            ? "story"
            : undefined,
      );
  }
}
export function waiting(q: Story["asked"][number]) {
  return q.askedAt > q.answeredAt && !q.problem;
}
function room(s: Story) {
  if (s.asked.filter(waiting).length >= 3)
    throw new Problem(409, "questions_pending", "Three questions are still waiting for an answer.");
}
