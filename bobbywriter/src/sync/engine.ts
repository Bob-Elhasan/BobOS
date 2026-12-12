// Two-way sync between a LocalStore and Google Drive's appDataFolder.
//
// Drive layout (all files in appDataFolder):
//   <kind>.<id>.json  one record; appProperties carry {updatedAt, deleted, enc}
//                     so a listing shows every version without downloading.
//   blob.<id>         one immutable attachment; appProperties {type, enc}.
//   meta.json         only with encryption: PBKDF2 salt and a key check.
//
// Conflicts are last-write-wins per record (see `wins`). Tombstones sync like
// any other record; nothing is ever hard-deleted remotely.

import { DecryptError, deriveKey, decrypt, encrypt, fromBase64, PBKDF2_ITERATIONS, randomBytes, toBase64, type Bytes } from "./crypto";
import type { DriveApi, DriveFile } from "./drive";
import { isSyncRecord, KINDS, versionOf, wins, type Kind, type LocalStore, type SyncRecord, type Version } from "./types";

export interface SyncProgress {
  phase: "listing" | "records" | "blobs" | "done";
  done: number;
  total: number;
}

export interface SyncOptions {
  drive: DriveApi;
  /** Enables end-to-end encryption. Every device must use the same one. */
  passphrase?: string;
  onProgress?: (p: SyncProgress) => void;
}

export interface SyncResult {
  pushed: number;
  pulled: number;
  blobsUp: number;
  blobsDown: number;
}

export const META_FILE = "meta.json";
const CHECK_TEXT = "bobbywriter-sync-key-check";

interface Meta {
  v: 1;
  kdf: "PBKDF2-SHA256";
  iterations: number;
  salt: string;
  /** CHECK_TEXT encrypted with the key, to reject a wrong passphrase up front. */
  check: string;
}

export const recordFileName = (kind: Kind, id: string) => `${kind}.${id}.json`;
export const blobFileName = (id: string) => `blob.${id}`;

export async function syncNow(store: LocalStore, opts: SyncOptions): Promise<SyncResult> {
  const { drive, onProgress } = opts;
  const result: SyncResult = { pushed: 0, pulled: 0, blobsUp: 0, blobsDown: 0 };

  onProgress?.({ phase: "listing", done: 0, total: 0 });
  const remote = indexRemote(await drive.list());
  // Fails here (before any local write) on a wrong or missing passphrase.
  const key = await resolveKey(drive, remote.get(META_FILE), opts.passphrase);

  // Plan record transfers from the listing alone.
  const pulls: { kind: Kind; file: DriveFile }[] = [];
  const pushes: { kind: Kind; rec: SyncRecord; file?: DriveFile }[] = [];
  for (const kind of KINDS) {
    const local = new Map((await store.list(kind)).map((r) => [r.id, r]));
    const prefix = `${kind}.`;
    for (const [name, file] of remote) {
      if (!name.startsWith(prefix) || !name.endsWith(".json")) continue;
      const id = name.slice(prefix.length, -".json".length);
      const mine = local.get(id);
      const theirs = remoteVersion(file);
      if (!mine || wins(theirs, versionOf(mine))) pulls.push({ kind, file });
    }
    for (const rec of local.values()) {
      const file = remote.get(recordFileName(kind, rec.id));
      if (!file || wins(versionOf(rec), remoteVersion(file))) pushes.push({ kind, rec, file });
    }
  }

  const total = pulls.length + pushes.length;
  let done = 0;
  const tick = () => onProgress?.({ phase: "records", done: ++done, total });

  // Download and decode every pull before writing any, so a bad file
  // aborts the sync with the local store untouched.
  const incoming: { kind: Kind; rec: SyncRecord }[] = [];
  for (const { kind, file } of pulls) {
    incoming.push({ kind, rec: await readRecord(drive, file, key) });
    tick();
  }
  for (const { kind, rec } of incoming) await store.put(kind, rec);
  result.pulled = incoming.length;

  for (const { kind, rec, file } of pushes) {
    const props = { updatedAt: String(rec.updatedAt), deleted: rec.deletedAt != null ? "1" : "0", enc: key ? "1" : "0" };
    const body = await seal(new TextEncoder().encode(JSON.stringify(rec)), key, "application/json");
    if (file) await drive.update(file.id, body, props);
    else await drive.create(recordFileName(kind, rec.id), body, props);
    result.pushed++;
    tick();
  }

  // Blobs are immutable, so presence is all that matters.
  const localBlobs = new Set(await store.listBlobIds());
  const up = [...localBlobs].filter((id) => !remote.has(blobFileName(id)));
  const down = [...remote.values()].filter((f) => f.name.startsWith("blob.") && !localBlobs.has(f.name.slice(5)));
  const blobTotal = up.length + down.length;
  let blobDone = 0;
  onProgress?.({ phase: "blobs", done: 0, total: blobTotal });

  for (const id of up) {
    const blob = await store.getBlob(id);
    if (blob) {
      const type = blob.type || blob.data.type || "application/octet-stream";
      const body = await seal(new Uint8Array(await blob.data.arrayBuffer()), key, type);
      await drive.create(blobFileName(id), body, { type, enc: key ? "1" : "0" });
      result.blobsUp++;
    }
    onProgress?.({ phase: "blobs", done: ++blobDone, total: blobTotal });
  }
  for (const file of down) {
    const type = file.appProperties?.type || "application/octet-stream";
    const bytes = await open(drive, file, key);
    await store.putBlob(file.name.slice(5), type, new Blob([bytes], { type }));
    result.blobsDown++;
    onProgress?.({ phase: "blobs", done: ++blobDone, total: blobTotal });
  }

  onProgress?.({ phase: "done", done: total + blobTotal, total: total + blobTotal });
  return result;
}

/** Name -> file. If two devices raced and created duplicates, keep the newest. */
function indexRemote(files: DriveFile[]): Map<string, DriveFile> {
  const byName = new Map<string, DriveFile>();
  for (const f of files) {
    const prev = byName.get(f.name);
    if (!prev) byName.set(f.name, f);
    else if (f.name === META_FILE) {
      // The oldest meta.json wins so all devices agree on one salt.
      if ((f.modifiedTime ?? "") < (prev.modifiedTime ?? "")) byName.set(f.name, f);
    } else if (wins(remoteVersion(f), remoteVersion(prev))) byName.set(f.name, f);
  }
  return byName;
}

function remoteVersion(f: DriveFile): Version {
  return { updatedAt: Number(f.appProperties?.updatedAt ?? 0) || 0, deleted: f.appProperties?.deleted === "1" };
}

/** Returns the AES key, creating meta.json on the first encrypted sync. */
async function resolveKey(drive: DriveApi, metaFile: DriveFile | undefined, passphrase?: string): Promise<CryptoKey | null> {
  if (!passphrase) {
    if (metaFile) throw new Error("Your synced notes are end-to-end encrypted. Enter the sync passphrase to continue.");
    return null;
  }
  if (!metaFile) {
    const salt = randomBytes(16);
    const key = await deriveKey(passphrase, salt, PBKDF2_ITERATIONS);
    const check = await encrypt(key, new TextEncoder().encode(CHECK_TEXT));
    const meta: Meta = { v: 1, kdf: "PBKDF2-SHA256", iterations: PBKDF2_ITERATIONS, salt: toBase64(salt), check: toBase64(check) };
    await drive.create(META_FILE, new Blob([JSON.stringify(meta)], { type: "application/json" }));
    return key;
  }
  const meta = JSON.parse(await (await drive.download(metaFile.id)).text()) as Meta;
  const key = await deriveKey(passphrase, fromBase64(meta.salt), meta.iterations);
  try {
    await decrypt(key, fromBase64(meta.check));
  } catch (e) {
    if (e instanceof DecryptError) throw new Error("Wrong sync passphrase: it does not match the one used to encrypt your synced notes.");
    throw e;
  }
  return key;
}

async function seal(plain: Bytes, key: CryptoKey | null, type: string): Promise<Blob> {
  if (!key) return new Blob([plain], { type });
  return new Blob([await encrypt(key, plain)], { type: "application/octet-stream" });
}

/** Downloads a file and decrypts it if it was uploaded encrypted. */
async function open(drive: DriveApi, file: DriveFile, key: CryptoKey | null): Promise<Bytes> {
  const bytes = new Uint8Array(await (await drive.download(file.id)).arrayBuffer());
  if (file.appProperties?.enc !== "1") return bytes;
  if (!key) throw new Error(`${file.name} is encrypted; a sync passphrase is required.`);
  return decrypt(key, bytes);
}

async function readRecord(drive: DriveApi, file: DriveFile, key: CryptoKey | null): Promise<SyncRecord> {
  let value: unknown;
  try {
    value = JSON.parse(new TextDecoder().decode(await open(drive, file, key)));
  } catch (e) {
    if (e instanceof SyntaxError) throw new Error(`Sync file ${file.name} is not valid JSON.`);
    throw e;
  }
  if (!isSyncRecord(value)) throw new Error(`Sync file ${file.name} does not hold a valid record.`);
  return { ...value, deletedAt: value.deletedAt ?? null };
}
