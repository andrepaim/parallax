import assert from "node:assert/strict";
import { test } from "node:test";
import { storedStory } from "../src/model.js";
import { project } from "../src/view.js";

test("a restricted sentence cannot support a claim, quote or answer", () => {
  const good = { source: 1, sentence: 0 };
  const restricted = { source: 2, sentence: 0 };
  const missing = { source: 1, sentence: 8 };
  const story = storedStory.parse({
    id: "s", savedAt: 1, builtAt: 2, seenAt: 3,
    sources: [
      { id: 1, state: "READ", sentences: ["Visible."] },
      { id: 2, state: "LIMITED", sentences: ["Private."] },
    ],
    events: [{ id: 1, refs: [good, restricted], relation: { text: "Private.", refs: [good, missing] } }],
    conflicts: [{ about: "Private.", firstRef: good, secondRef: restricted }],
    sayings: [{ id: 1, position: 1, ref: restricted, addedAt: 4 }],
    asked: [{ id: 2, askedAt: 3, answeredAt: 4, points: [
      { text: "Private.", refs: [good, restricted] }, { text: "Private.", refs: [missing] },
      { text: "Supported.", refs: [good] },
    ] }],
  });
  const view = project(story).view(undefined, 5);
  assert.equal(view.fresh, 0);
  assert(!JSON.stringify(view).includes("Private."));
  assert.equal(view.events[0]?.passages[0]?.quote, "Visible.");
  assert.deepEqual(view.asked[0]?.points.map(p => p.text), ["Supported."]);
});

test("order undated plans and quotations, group alternate article URLs and retain new marks", () => {
  const entry = project(storedStory.parse({
    id: "s", savedAt: 1, builtAt: 2, seenAt: 3,
    sources: [
      { id: 1, state: "READ", url: "https://www.news.example/report", sentences: ["Some context."] },
      { id: 2, state: "READ", url: "https://news.example/report/amp/", sentences: ["Council approves construction."] },
    ],
    events: [
      { id: 1, date: "2026-01-03", title: "Council approves construction", addedAt: 4,
        refs: [{ source: 1, sentence: 0 }, { source: 2, sentence: 0 }] },
      { id: 2, planned: true, addedAt: 3 },
      { id: 3, addedAt: 1 },
    ],
  }));
  const view = entry.view({ step: "READ", runAt: 1234 }, 5);
  assert.deepEqual(view.events.map(e => e.id), [2, 1, 3]);
  assert.equal(view.events[1]?.passages[0]?.quote, "Council approves construction.");
  assert.equal(view.events[1]?.read.length, 1);
  assert.equal(view.nextCheck, 1234);
  assert.equal(view.fresh, 1);
  assert.deepEqual(entry.row().marks, [{ date: "2026-01-03", new: true, planned: false }]);
});
