import { readDesk } from "./database.js";
import { jobStep, storedStory } from "./model.js";
import { project } from "./view.js";

function decode(id: unknown, body: unknown) {
  if (typeof body !== "string") throw new Error("Missing story");
  const story = storedStory.parse(JSON.parse(body));
  if (id !== story.id) throw new Error("Mismatched story ID");
  return story;
}

export function desk(file: string) {
  const records = readDesk(file, db =>
    db.prepare("SELECT id, body FROM story WHERE deleted_at IS NULL ORDER BY saved_at DESC").all());
  const rows = records.map(row => project(decode(row.id, row.body)).row());
  rows.sort((a, b) => Number(b.fresh > 0) - Number(a.fresh > 0)
    || Number(b.needsText) - Number(a.needsText)
    || Math.max(b.newsAt, b.savedAt) - Math.max(a.newsAt, a.savedAt));
  return { rows, search: false };
}

export function story(file: string, id: string, at: number) {
  const row = readDesk(file, db => db.prepare(`
    SELECT body, step, run_at FROM story LEFT JOIN job ON job.story = story.id
     WHERE story.id = ? AND deleted_at IS NULL
  `).get(id));
  if (!row) return;
  const entry = project(decode(id, row.body));
  if (row.step === null) return entry.view(undefined, at);
  if (typeof row.run_at !== "number" || !Number.isSafeInteger(row.run_at)) throw new Error("Invalid job time");
  return entry.view({ step: jobStep.parse(row.step), runAt: row.run_at }, at);
}
