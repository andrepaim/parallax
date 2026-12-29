import { readDesk } from "./database.js";
import { jobStep, storedStory } from "./model.js";
import { project } from "./view.js";

function decode(id: unknown, body: unknown) {
  if (typeof body !== "string") throw new Error("Missing story");
  const story = storedStory.parse(JSON.parse(body));
  if (id !== story.id) throw new Error("Mismatched story ID");
  return story;
}

export function desk(file: string, busy: ((id: string) => boolean) | undefined, userId: string) {
  const records = readDesk(file, (db) =>
    db
      .prepare(
        "SELECT id, body FROM owned_story WHERE user_id=? AND deleted_at IS NULL ORDER BY saved_at DESC",
      )
      .all(userId),
  );
  const rows = records.map((row) => {
    const s = decode(row.id, row.body);
    const view = project(s).row();
    if (busy?.(s.id)) view.doing = "Updating the story";
    return { ...view, ...(s.problemCode ? { problemCode: s.problemCode, retryAt: s.retryAt } : {}) };
  });
  rows.sort(
    (a, b) =>
      Number(b.fresh > 0) - Number(a.fresh > 0) ||
      Number(b.needsText || !!b.doing) - Number(a.needsText || !!a.doing) ||
      Math.max(b.newsAt, b.savedAt) - Math.max(a.newsAt, a.savedAt),
  );
  return { rows, search: false };
}

export function story(
  file: string,
  id: string,
  at: number,
  busy: ((id: string) => boolean) | undefined,
  userId: string,
) {
  const row = readDesk(file, (db) =>
    db
      .prepare(
        `
    SELECT body, step, run_at FROM owned_story story LEFT JOIN job ON job.story = story.id
     WHERE story.user_id=? AND story.id = ? AND deleted_at IS NULL
  `,
      )
      .get(userId, id),
  );
  if (!row) return;
  const s = decode(id, row.body);
  const entry = project(s);
  const extra = s.problemCode ? { problemCode: s.problemCode, retryAt: s.retryAt } : {};
  if (row.step === null) return { ...entry.view(undefined, at), ...extra };
  if (typeof row.run_at !== "number" || !Number.isSafeInteger(row.run_at))
    throw new Error("Invalid job time");
  const view = entry.view({ step: jobStep.parse(row.step), runAt: row.run_at }, at);
  return { ...view, ...extra, ...(busy?.(id) ? { doing: "Updating the story", nextCheck: undefined } : {}) };
}
