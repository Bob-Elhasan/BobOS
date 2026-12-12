import type { Folder, Note, Notebook } from "./types";

// Local-first store on IndexedDB. Deletes are tombstones (deletedAt) so a
// later sync step can propagate them instead of resurrecting old data.

const DB_NAME = "bobbywriter";
type Store = "notes" | "folders" | "notebooks" | "blobs";
let dbp: Promise<IDBDatabase> | null = null;

function open(): Promise<IDBDatabase> {
  dbp ??= new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 3);
    req.onupgradeneeded = () => {
      const db = req.result;
      for (const s of ["notes", "folders", "notebooks", "blobs"] as Store[]) {
        if (!db.objectStoreNames.contains(s)) db.createObjectStore(s, { keyPath: "id" });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
  return dbp;
}

async function tx<T>(store: Store, mode: IDBTransactionMode, run: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const db = await open();
  return new Promise((resolve, reject) => {
    const r = run(db.transaction(store, mode).objectStore(store));
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error);
  });
}

export async function loadNotes(): Promise<Note[]> {
  const all = await tx<Partial<Note>[]>("notes", "readonly", (s) => s.getAll());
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
