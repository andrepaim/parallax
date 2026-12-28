import { z } from "zod";

// Read projection of Model.kt. Never write these partial objects back to disk.
// Defaults cover older Gson records. Unknown fields stay out of API replies.
const text = z.string().default("");
const int = z.int().default(0);
const flag = z.boolean().default(false);
const list = <T extends z.ZodType>(item: T) => z.array(item).default([]);
const site = z.enum(["ARTICLE", "TEXT", "X", "REDDIT", "HACKER_NEWS"]);
const ref = z.object({ source: z.int(), sentence: z.int() });
const note = z.object({ text, refs: list(ref) });
const reading = z.object({ title: text, url: text, publisher: text, date: text, official: flag, found: flag });
const source = z.object({
  id: z.int(), url: text, title: text, publisher: text, published: text, sentences: list(z.string()),
  state: z.enum(["WAITING", "READ", "COPY", "OFF_TOPIC", "LIMITED", "FAILED"]).default("WAITING"),
  origin: z.enum(["SAVED", "LINKED", "SEARCH", "WEB", "OFFICIAL", "PASTED"]).default("SEARCH"),
  reason: text, addedAt: int,
});
const thread = z.object({
  id: z.string(), site: site.default("HACKER_NEWS"), url: text, title: text, total: int,
  comments: list(z.object({ id: z.string(), author: text, text, posted: text })),
});
const evidence = { refs: list(ref), dated: list(ref), passing: list(z.int()) };
const event = z.object({
  id: z.int(), date: text, end: z.string().nullish(), stated: flag, planned: flag, title: text, text,
  addedAt: int, ...evidence, judged: list(ref), found: list(reading), lookedAt: int,
  relation: note.nullish(), relatedAt: int,
});
const question = z.object({
  id: z.int(), text, askedAt: int, answeredAt: int, missing: text, problem: text,
  read: list(z.int()), known: list(z.int()),
  points: list(z.object({
    text, ...evidence, comments: list(z.object({ thread: z.string(), comment: z.string() })),
  })),
});

export const storedStory = z.object({
  id: z.string().min(1), savedAt: z.int(),
  seed: z.object({
    site: site.default("ARTICLE"), url: text, title: text, author: text, published: text,
    sentences: list(z.string()), pasted: flag,
  }).prefault({}),
  topic: z.object({ name: text }).nullish(),
  headline: text, summary: note.nullish(), sources: list(source), threads: list(thread),
  events: list(event), question: text, positions: list(z.object({ id: z.int(), name: text, summary: text })),
  sayings: list(z.object({
    id: z.int(), position: z.int(), event: z.int().nullish(), ref, speaker: text, addedAt: int,
  })),
  talk: list(z.object({
    position: z.int(), thread: z.string(), comments: list(z.string()), example: text,
    event: z.int().nullish(), addedAt: int,
  })),
  agreed: list(note), open: list(note),
  conflicts: list(z.object({ about: text, first: text, firstRef: ref, second: text, secondRef: ref, note: text })),
  following: z.boolean().default(true), builtAt: int, seenAt: int, checkedAt: int, newsAt: int,
  needsText: flag, problem: text, asked: list(question),
});

export const jobStep = z.enum([
  "OPEN", "NAME", "SEARCH", "READ", "GROUP", "POSITIONS", "DISCUSS", "COMMENTS",
  "EXTEND", "READ_MORE", "GROUP_MORE", "POSITIONS_MORE", "DONE",
]);

export type Story = z.infer<typeof storedStory>;
export type Ref = z.infer<typeof ref>;
export type Note = z.infer<typeof note>;
export type Source = z.infer<typeof source>;
export type Talk = Story["talk"][number];
export type Thread = Story["threads"][number];
export type Job = { step: z.infer<typeof jobStep>; runAt: number };
