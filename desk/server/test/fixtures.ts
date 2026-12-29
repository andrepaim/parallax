import { storedStory, type Story } from "../src/model.js";
import { Store, day } from "../src/store.js";

// The invented story shared by the HTTP contract and browser. All timestamps
// are relative to the caller's clock so the demo always has fresh updates.
export function quarry(now: number) {
  return storedStory.parse({
    id: "quarry",
    savedAt: now - 6 * day,
    seed: {
      site: "X",
      url: "https://x.com/tomasreyk/status/2063381",
      author: "@tomasreyk",
      published: "2026-12-09",
      sentences: [
        "Nine years of my commits are in Quarry.",
        "Today I learned they belong to a pricing strategy.",
      ],
    },
    topic: {
      name: "Quarry changes its licence",
      language: "en",
      country: "US",
      searchLanguage: "en",
    },
    headline: "Quarry left open source. A fork now has a foundation behind it.",
    summary: {
      text: "Quarry Labs moved its database to a licence that blocks competing cloud services.",
      refs: [
        {
          source: 1,
          sentence: 1,
        },
      ],
    },
    sources: [
      {
        id: 1,
        url: "https://quarrylabs.example/1",
        title: "A new licence",
        publisher: "quarrylabs",
        published: "2026-12-08",
        sentences: [
          "We are changing how Quarry is licensed.",
          "Starting with version 5, Quarry may not be offered as a competing hosted service.",
          "We can’t fund a team while others resell its work.",
          "About 12% of the current code came from outside.",
        ],
        origin: "SEARCH",
        state: "READ",
        grouped: true,
        placed: true,
      },
      {
        id: 2,
        url: "https://openletter.example/2",
        title: "Open letter",
        publisher: "openletter",
        published: "2026-12-09",
        sentences: [
          "To the board of Quarry Labs.",
          "We, 212 contributors, ask you to reverse this decision.",
          "I gave my work to a commons, not to a company.",
          "About 40% of commits came from outside the company.",
        ],
        origin: "SEARCH",
        state: "READ",
        grouped: true,
        placed: true,
      },
      {
        id: 3,
        url: "https://commons.example/3",
        title: "Commons Foundation",
        publisher: "commons",
        published: "2026-12-23",
        sentences: [
          "The board voted on 23 December.",
          "OpenQuarry joins the Commons Foundation as an incubating project.",
          "No member can change the licence alone, and that includes us.",
          "<img src=x onerror=\"document.title='broken'\"> is not markup.",
        ],
        origin: "SEARCH",
        state: "READ",
        grouped: true,
        placed: true,
      },
      {
        id: 4,
        url: "https://weekly.example/4",
        title: "Build Weekly",
        publisher: "weekly",
        origin: "SEARCH",
        state: "LIMITED",
        reason: "This page needs a subscription or sign-in.",
      },
    ],
    threads: [
      {
        id: "hn-1",
        site: "HACKER_NEWS",
        url: "https://news.ycombinator.com/item?id=1",
        title: "Quarry changes its licence",
        total: 80,
        comments: [
          {
            id: "11",
            author: "ann",
            text: "If you sell it, you should help pay for it.",
          },
          {
            id: "12",
            author: "bob",
            text: "Hosting companies should pay their share.",
          },
        ],
        readAt: now,
        sorted: ["11", "12"],
      },
    ],
    events: [
      {
        id: 1,
        date: "2026-12-08",
        stated: true,
        title: "Quarry changes its licence",
        text: "Version 5 will forbid competing hosted services.",
        refs: [
          {
            source: 1,
            sentence: 1,
          },
        ],
        addedAt: now - 5 * day,
      },
      {
        id: 2,
        date: "2026-12-09",
        title: "Contributors publish an open letter",
        text: "212 people ask for the change to be reversed.",
        refs: [
          {
            source: 2,
            sentence: 1,
          },
        ],
        addedAt: now - 5 * day,
      },
      {
        id: 3,
        date: "2026-12-23",
        stated: true,
        title: "A foundation adopts the fork",
        text: "OpenQuarry gets neutral ownership.",
        refs: [
          {
            source: 3,
            sentence: 1,
          },
          {
            source: 3,
            sentence: 3,
          },
          {
            source: 2,
            sentence: 0,
          },
        ],
        addedAt: now - 60 * 60_000,
        dated: [
          {
            source: 2,
            sentence: 0,
          },
        ],
        passing: [2],
        judged: [
          {
            source: 3,
            sentence: 1,
          },
          {
            source: 3,
            sentence: 3,
          },
          {
            source: 2,
            sentence: 0,
          },
        ],
        relation: {
          text: "Tomas Reyk, who wrote the post, signed the letter that asked for a neutral owner. The foundation now is one.",
          refs: [
            {
              source: 2,
              sentence: 1,
            },
            {
              source: 3,
              sentence: 2,
            },
          ],
        },
        relatedAt: now,
      },
      {
        id: 4,
        date: "2027-01-15",
        stated: true,
        planned: true,
        title: "Quarry 5 is due",
        text: "The first version under the new licence.",
        refs: [
          {
            source: 1,
            sentence: 1,
          },
        ],
        addedAt: now - 5 * day,
        passing: [1],
        judged: [
          {
            source: 1,
            sentence: 1,
          },
        ],
        found: [
          {
            title: "Quarry 5 release plan <b>",
            url: "https://quarrylabs.example/plan",
            publisher: "quarrylabs",
            date: "2026-12-10",
            official: true,
            found: true,
          },
        ],
        lookedAt: now,
        relatedAt: now,
      },
    ],
    question: "Was it fair for Quarry Labs to change the licence?",
    positions: [
      {
        id: 11,
        name: "The company has to earn from it",
        summary: "Cloud providers sold Quarry without paying for its development.",
      },
      {
        id: 12,
        name: "Contributors were promised open source",
        summary: "People gave their work under terms the company then changed.",
      },
      {
        id: 13,
        name: "Who governs it matters more than the licence",
        summary: "A single owner can always change the terms.",
      },
    ],
    sayings: [
      {
        id: 21,
        position: 11,
        event: 1,
        ref: {
          source: 1,
          sentence: 2,
        },
        speaker: "Ines Calder, Quarry Labs",
        addedAt: now - 5 * day,
      },
      {
        id: 22,
        position: 12,
        event: 2,
        ref: {
          source: 2,
          sentence: 2,
        },
        speaker: "Tomas Reyk, former maintainer",
        addedAt: now - 5 * day,
      },
      {
        id: 23,
        position: 13,
        event: 3,
        ref: {
          source: 3,
          sentence: 2,
        },
        speaker: "Ada Lindqvist, Commons Foundation",
        addedAt: now - 60 * 60_000,
      },
    ],
    talk: [
      {
        position: 11,
        thread: "hn-1",
        comments: ["11", "12"],
        example: "11",
        event: 1,
        addedAt: now - 5 * day,
      },
    ],
    agreed: [
      {
        text: "Versions up to 4.8 stay open.",
        refs: [
          {
            source: 1,
            sentence: 1,
          },
        ],
      },
    ],
    open: [
      {
        text: "Whether large customers will move to the fork.",
        refs: [
          {
            source: 3,
            sentence: 1,
          },
        ],
      },
    ],
    conflicts: [
      {
        about: "Share of outside work",
        first: "12%",
        firstRef: {
          source: 1,
          sentence: 3,
        },
        second: "40%",
        secondRef: {
          source: 2,
          sentence: 3,
        },
        note: "One counts surviving code and the other counts commits.",
      },
    ],
    following: true,
    builtAt: now - 4 * day,
    seenAt: now - 2 * day,
    checkedAt: now - 20 * 60_000,
    newsAt: now - 60 * 60_000,
    nextId: 30,
  });
}

export function populate(file: string, demo = false) {
  const now = Date.now(),
    store = new Store(file);
  const add = (s: Story, link: string | null = null) =>
    store.db
      .prepare("INSERT INTO story(id,link,saved_at,body) VALUES(?,?,?,?)")
      .run(s.id, link, s.savedAt, JSON.stringify(s));
  try {
    const s = quarry(now);
    add(s, "x:2063381");
    store.schedule(s.id, "SEARCH", now + (demo ? day / 4 : day), demo ? 0 : 1);
    if (!demo) return;
    const url = "https://www.reddit.com/r/a/comments/abcdef/";
    add(
      storedStory.parse({
        id: "closed",
        savedAt: now - day,
        seed: { site: "REDDIT", url },
        needsText: true,
        problem:
          "Reddit didn’t let Parallax open this thread. Paste the post or the comments you want to keep.",
      }),
      "reddit:abcdef",
    );
    add(
      storedStory.parse({
        id: "talk",
        savedAt: now - 2 * day,
        headline: "Only a discussion",
        seed: s.seed,
        threads: s.threads,
        positions: s.positions.slice(0, 2),
        question: s.question,
        builtAt: s.builtAt,
        seenAt: now,
        nextId: 30,
        talk: ["11", "12"].map((id) => ({
          position: Number(id),
          thread: "hn-1",
          comments: [id],
          example: id,
          addedAt: now - 5 * day,
        })),
      }),
    );
  } finally {
    store.close();
  }
}
