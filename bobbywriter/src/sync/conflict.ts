// Sync merges per record by last write wins. If the same page was edited on
// two devices between syncs, the older edit would vanish. Before a newer
// remote version replaces a page edited here since the last sync, keep the
// local version as a separate "conflict copy" page instead.
import type { Note } from "../types";

const sameContent = (a: Note, b: Note) =>
  a.body === b.body && a.title === b.title && JSON.stringify(a.ink?.strokes ?? null) === JSON.stringify(b.ink?.strokes ?? null) &&
  JSON.stringify(a.ink?.objects ?? null) === JSON.stringify(b.ink?.objects ?? null);

/**
 * The copy to keep, or null. lastSync 0 means "never synced here", when
 * there is nothing to compare against, so no copy is made.
 */
export function conflictCopy(local: Note | undefined, incoming: Note, lastSync: number, id: string, now: number): Note | null {
  if (!local || !lastSync) return null;
  if (local.deletedAt !== null || incoming.deletedAt !== null) return null;
  if (local.updatedAt <= lastSync) return null;
  if (sameContent(local, incoming)) return null;
  const base = local.title?.trim() || (local.kind === "text" ? "" : "Page");
  return {
    ...local,
    id,
    title: local.kind === "ink" || base ? `${base || "Page"} (conflict copy)` : local.title,
    body: local.kind === "text" && !local.title ? local.body.replace(/^(.*)$/m, (l) => `${l} (conflict copy)`) : local.body,
    pinned: false,
    createdAt: local.createdAt,
    updatedAt: now,
    autoText: undefined,
    autoKey: undefined,
  };
}
