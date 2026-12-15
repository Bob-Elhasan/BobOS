import type { Folder, Note, Notebook } from "./types";
import { activeSpace, dbNameOf } from "./spaces";

// Local-first store on IndexedDB. Deletes are tombstones (deletedAt) so a
// later sync step can propagate them instead of resurrecting old data.

// Each space has its own database; the app works on the active one.
type Store = "notes" | "folders" | "notebooks" | "blobs";
const conns = new Map<string, Promise<IDBDatabase>>();
let current: string | null = null; // resolved on first use, so importing this module touches no storage
const cur = () => (current ??= dbNameOf(activeSpace().id));

/** Point the store at another space's database. */
export function useSpaceDb(spaceId: string) { current = dbNameOf(spaceId); }

/** Delete a space's database for good. */
export async function dropSpaceDb(spaceId: string): Promise<void> {
  const name = dbNameOf(spaceId);
  const c = conns.get(name);
  conns.delete(name);
  if (c) (await c).close();
  await new Promise<void>((resolve) => { const r = indexedDB.deleteDatabase(name); r.onsuccess = r.onerror = r.onblocked = () => resolve(); });
}

function open(name = cur()): Promise<IDBDatabase> {
  let p = conns.get(name);
  if (p) return p;
  p = new Promise((resolve, reject) => {
    const req = indexedDB.open(name, 3);
    req.onupgradeneeded = () => {
      const db = req.result;
      for (const s of ["notes", "folders", "notebooks", "blobs"] as Store[]) {
        if (!db.objectStoreNames.contains(s)) db.createObjectStore(s, { keyPath: "id" });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
  conns.set(name, p);
  return p;
}

async function tx<T>(store: Store, mode: IDBTransactionMode, run: (s: IDBObjectStore) => IDBRequest<T>, name = cur()): Promise<T> {
  const db = await open(name);
  return new Promise((resolve, reject) => {
    const r = run(db.transaction(store, mode).objectStore(store));
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error);
  });
}

export async function loadNotes(spaceId?: string): Promise<Note[]> {
  const all = await tx<Partial<Note>[]>("notes", "readonly", (s) => s.getAll(), spaceId ? dbNameOf(spaceId) : undefined);
  // Notes saved before notebooks and ink pages existed lack these fields.
  return all.map((n) => ({ kind: "text", body: "", notebookId: null, folderId: null, pinned: false, deletedAt: null, ...n }) as Note);
}
export async function loadFolders(): Promise<Folder[]> {
  const all = await tx<Partial<Folder>[]>("folders", "readonly", (s) => s.getAll());
  return all.map((f) => ({ parentId: null, deletedAt: null, ...f }) as Folder);
}
export const loadNotebooks = () => tx<Notebook[]>("notebooks", "readonly", (s) => s.getAll());
export const saveNote = (n: Note) => tx("notes", "readwrite", (s) => s.put(n));
export const saveFolder = (f: Folder) => tx("folders", "readwrite", (s) => s.put(f));
export const saveNotebook = (b: Notebook) => tx("notebooks", "readwrite", (s) => s.put(b));
export const purgeNote = (id: string) => tx("notes", "readwrite", (s) => s.delete(id));

export interface StoredBlob { id: string; type: string; data: Blob; createdAt: number }
/** Blobs are immutable: a new id for every new file. */
export const putBlob = (id: string, type: string, data: Blob) => tx("blobs", "readwrite", (s) => s.put({ id, type, data, createdAt: Date.now() }));
export const getBlob = (id: string) => tx<StoredBlob | undefined>("blobs", "readonly", (s) => s.get(id));
export const listBlobIds = async () => (await tx<IDBValidKey[]>("blobs", "readonly", (s) => s.getAllKeys())).map(String);
export const deleteBlob = (id: string) => tx("blobs", "readwrite", (s) => s.delete(id));
export async function storeFile(data: Blob): Promise<string> {
  const id = uid();
  await putBlob(id, data.type || "application/octet-stream", data);
  return id;
}

export const uid = () => (crypto.randomUUID ? crypto.randomUUID() : Math.random().toString(36).slice(2) + Date.now().toString(36));

/** Write into another space's database (moving pages between spaces). */
export const saveNoteIn = (spaceId: string, n: Note) => tx("notes", "readwrite", (s) => s.put(n), dbNameOf(spaceId));
export const putBlobIn = (spaceId: string, b: StoredBlob) => tx("blobs", "readwrite", (s) => s.put(b), dbNameOf(spaceId));
