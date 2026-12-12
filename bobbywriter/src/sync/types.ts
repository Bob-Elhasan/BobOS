// Storage adapter the sync and backup code is written against, so it stays
// independent of IndexedDB (the app wires db.ts to it; tests use memory).

export type Kind = "notes" | "folders" | "notebooks";
export const KINDS: readonly Kind[] = ["notes", "folders", "notebooks"];

export interface SyncRecord {
  id: string;
  updatedAt: number;
  /** Tombstone: records are never hard-deleted, only marked. */
  deletedAt: number | null;
  [k: string]: unknown;
}

export interface LocalStore {
  list(kind: Kind): Promise<SyncRecord[]>;
  put(kind: Kind, rec: SyncRecord): Promise<void>;
  listBlobIds(): Promise<string[]>;
  getBlob(id: string): Promise<{ type: string; data: Blob } | undefined>;
  putBlob(id: string, type: string, data: Blob): Promise<void>;
}

/** The two facts last-write-wins needs about one version of a record. */
export interface Version {
  updatedAt: number;
  deleted: boolean;
}

/**
 * Last write wins; on equal updatedAt the tombstone wins, so a delete and an
 * edit made in the same millisecond converge on "deleted" everywhere.
 * Returns true when `incoming` should replace `current`.
 */
export function wins(incoming: Version, current: Version): boolean {
  if (incoming.updatedAt !== current.updatedAt) return incoming.updatedAt > current.updatedAt;
  return incoming.deleted && !current.deleted;
}

export const versionOf = (r: SyncRecord): Version => ({ updatedAt: r.updatedAt, deleted: r.deletedAt != null });

/** Light shape check for records read from Drive or a backup file. */
export function isSyncRecord(v: unknown): v is SyncRecord {
  if (typeof v !== "object" || v === null) return false;
  const r = v as Record<string, unknown>;
  return (
    typeof r.id === "string" &&
    typeof r.updatedAt === "number" &&
    (r.deletedAt === null || typeof r.deletedAt === "number" || r.deletedAt === undefined)
  );
}
