import { z } from "zod";

// Preserve fields added by other desk versions while applying changes.
// Defaults cover older Gson records. Unknown fields stay out of API replies.
const text = z.string().default("");
const int = z.int().default(0);
const flag = z.boolean().default(false);
const list = <T extends z.ZodType>(item: T) => z.array(item).default([]);
const site = z.enum(["ARTICLE", "TEXT", "X", "REDDIT", "HACKER_NEWS"]);
const ref = z.looseObject({ source: z.int(), sentence: z.int() });
const note = z.looseObject({ text, refs: list(ref) });
const reading = z.looseObject({
  title: text,
  url: text,
  publisher: text,
  date: text,
  official: flag,
  found: flag,
});
export const source = z.looseObject({
  id: z.int(),
  url: text,
  title: text,
  publisher: text,
  published: text,
  sentences: list(z.string()),
  state: z.enum(["WAITING", "READ", "COPY", "OFF_TOPIC", "LIMITED", "FAILED"]).default("WAITING"),
  origin: z.enum(["SAVED", "LINKED", "SEARCH", "WEB", "OFFICIAL", "PASTED"]).default("SEARCH"),
  reason: text,
  addedAt: int,
  grouped: flag,
  placed: flag,
  copyOf: z.int().nullish(),
});
export const thread = z.looseObject({
  id: z.string(),
  site: site.default("HACKER_NEWS"),
  url: text,
  title: text,
  total: int,
  comments: list(z.looseObject({ id: z.string(), author: text, text, posted: text, likes: int })),
  readAt: int,
  sorted: list(z.string()),
});
const evidence = { refs: list(ref), dated: list(ref), passing: list(z.int()) };
export const event = z.looseObject({
  id: z.int(),
  date: text,
  end: z.string().nullish(),
  stated: flag,
  planned: flag,
  context: flag,
  title: text,
  text,
  addedAt: int,
  ...evidence,
  judged: list(ref),
  query: text,
  found: list(reading),
  lookedAt: int,
  relation: note.nullish(),
  relatedAt: int,
});
export const question = z.looseObject({
  id: z.int(),
  text,
  allowWeb: flag,
  // Keep only cited excerpts with the question. A lookup must never change the
  // story's source IDs, timeline, update counts or background jobs.
  web: z
    .object({
      status: z.enum(["searching", "found", "empty", "unavailable"]),
      points: list(
        z.object({
          text: z.string(),
          passages: list(
            z.object({
              url: z.string(),
              title: text,
              publisher: text,
              date: text,
              before: text,
              quote: z.string().min(1),
              after: text,
            }),
          ),
        }),
      ),
    })
    .optional(),
  askedAt: int,
  answeredAt: int,
  missing: text,
  problem: text,
  read: list(z.int()),
  known: list(z.int()),
  points: list(
    z.looseObject({
      text,
      ...evidence,
      comments: list(z.looseObject({ thread: z.string(), comment: z.string() })),
    }),
  ),
});

export const storedStory = z.looseObject({
  id: z.string().min(1),
  savedAt: z.int(),
  seed: z
    .looseObject({
      site: site.default("ARTICLE"),
      url: text,
      title: text,
      author: text,
      published: text,
      sentences: list(z.string()),
      pasted: flag,
      outbound: z.string().nullish(),
    })
    .prefault({}),
  topic: z
    .looseObject({
      name: text,
      language: z.string().default("en"),
      country: z.string().default("US"),
      searchLanguage: z.string().default("en"),
      discussion: text,
      names: list(z.string()),
      queries: list(z.string()),
    })
    .nullish(),
  headline: text,
  headlineReviewed: flag,
  summary: note.nullish(),
  sources: list(source),
  threads: list(thread),
  events: list(event),
  question: text,
  positions: list(z.looseObject({ id: z.int(), name: text, summary: text, addedAt: int })),
  sayings: list(
    z.looseObject({
      id: z.int(),
      position: z.int(),
      event: z.int().nullish(),
      ref,
      speaker: text,
      addedAt: int,
      moved: flag,
    }),
  ),
  talk: list(
    z.looseObject({
      position: z.int(),
      thread: z.string(),
      comments: list(z.string()),
      example: text,
      event: z.int().nullish(),
      addedAt: int,
    }),
  ),
  agreed: list(note),
  open: list(note),
  conflicts: list(
    z.looseObject({ about: text, first: text, firstRef: ref, second: text, secondRef: ref, note: text }),
  ),
  following: z.boolean().default(true),
  builtAt: int,
  seenAt: int,
  checkedAt: int,
  newsAt: int,
  nextId: z.int().positive().default(1),
  coveredAt: int,
  pagesAt: int,
  searchedWebAt: int,
  notices: list(z.string()),
  problemCode: text,
  retryAt: int,
  needsText: flag,
  problem: text,
  asked: list(question),
});

export const jobStep = z.enum([
  "OPEN",
  "NAME",
  "SEARCH",
  "READ",
  "GROUP",
  "POSITIONS",
  "DISCUSS",
  "COMMENTS",
  "EXTEND",
  "READ_MORE",
  "GROUP_MORE",
  "POSITIONS_MORE",
  "DONE",
]);

export type Story = z.infer<typeof storedStory>;
export type Ref = z.infer<typeof ref>;
export type Note = z.infer<typeof note>;
export type Source = z.infer<typeof source>;
export type Talk = Story["talk"][number];
export type Thread = Story["threads"][number];
export type Job = { step: z.infer<typeof jobStep>; runAt: number };
