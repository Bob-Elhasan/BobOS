// Single-file JSON backup of everything in the LocalStore, blobs inlined as
// base64. Import merges with the same last-write-wins rule as sync, so
// restoring an old backup never overwrites newer local edits.

import { fromBase64, toBase64 } from "./crypto";
import { isSyncRecord, KINDS, versionOf, wins, type Kind, type LocalStore, type SyncRecord } from "./types";

export const BACKUP_FORMAT = "bobbywriter-backup";
export const BACKUP_VERSION = 1;

export interface BackupFile {
  format: typeof BACKUP_FORMAT;
  version: number;
  exportedAt: number;
  records: Record<Kind, SyncRecord[]>;
  blobs: { id: string; type: string; data: string }[];
}

export async function exportBackup(store: LocalStore): Promise<Blob> {
  const records = {} as Record<Kind, SyncRecord[]>;
  for (const kind of KINDS) records[kind] = await store.list(kind);
  const blobs: BackupFile["blobs"] = [];
  for (const id of await store.listBlobIds()) {
    const b = await store.getBlob(id);
    if (b) blobs.push({ id, type: b.type || b.data.type, data: toBase64(new Uint8Array(await b.data.arrayBuffer())) });
  }
  const file: BackupFile = { format: BACKUP_FORMAT, version: BACKUP_VERSION, exportedAt: Date.now(), records, blobs };
  return new Blob([JSON.stringify(file)], { type: "application/json" });
}

/** Returns how many records and blobs were actually written. */
export async function importBackup(store: LocalStore, file: Blob): Promise<{ records: number; blobs: number }> {
  let parsed: Partial<BackupFile>;
  try {
    parsed = JSON.parse(await file.text()) as Partial<BackupFile>;
  } catch {
    throw new Error("This file is not a BobbyWriter backup (not valid JSON).");
  }
  if (parsed?.format !== BACKUP_FORMAT || typeof parsed.version !== "number") {
    throw new Error("This file is not a BobbyWriter backup.");
  }
  if (parsed.version > BACKUP_VERSION) {
    throw new Error("This backup was made by a newer BobbyWriter; please update the app first.");
  }

  // Validate everything before writing anything.
  const plan: { kind: Kind; rec: SyncRecord }[] = [];
  for (const kind of KINDS) {
    const list = parsed.records?.[kind] ?? [];
    if (!Array.isArray(list) || !list.every(isSyncRecord)) throw new Error(`Backup has invalid ${kind} records.`);
    const local = new Map((await store.list(kind)).map((r) => [r.id, r]));
    for (const rec of list) {
      const norm = { ...rec, deletedAt: rec.deletedAt ?? null };
      const mine = local.get(rec.id);
      if (!mine || wins(versionOf(norm), versionOf(mine))) plan.push({ kind, rec: norm });
    }
  }
  const blobs = parsed.blobs ?? [];
  if (!Array.isArray(blobs) || !blobs.every((b) => typeof b?.id === "string" && typeof b.data === "string")) {
    throw new Error("Backup has invalid attachments.");
  }

  for (const { kind, rec } of plan) await store.put(kind, rec);
  // Blobs are immutable: only add ones this device does not have.
  const have = new Set(await store.listBlobIds());
  let blobCount = 0;
  for (const b of blobs) {
    if (have.has(b.id)) continue;
    const type = b.type || "application/octet-stream";
    await store.putBlob(b.id, type, new Blob([fromBase64(b.data)], { type }));
    have.add(b.id);
    blobCount++;
  }
  return { records: plan.length, blobs: blobCount };
}
