import type { Folder, Note } from "./types";

// Local-first store on IndexedDB. Deletes are tombstones (deletedAt) so a
// later sync step can propagate them instead of resurrecting old data.

const DB_NAME = "bobbywriter";
let dbp: Promise<IDBDatabase> | null = null;

function open(): Promise<IDBDatabase> {
  dbp ??= new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1);
    req.onupgradeneeded = () => {
      req.result.createObjectStore("notes", { keyPath: "id" });
      req.result.createObjectStore("folders", { keyPath: "id" });
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
  return dbp;
}

async function tx<T>(store: "notes" | "folders", mode: IDBTransactionMode, run: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const db = await open();
  return new Promise((resolve, reject) => {
    const r = run(db.transaction(store, mode).objectStore(store));
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error);
  });
}

export const loadNotes = () => tx<Note[]>("notes", "readonly", (s) => s.getAll());
export const loadFolders = () => tx<Folder[]>("folders", "readonly", (s) => s.getAll());
export const saveNote = (n: Note) => tx("notes", "readwrite", (s) => s.put(n));
export const saveFolder = (f: Folder) => tx("folders", "readwrite", (s) => s.put(f));
export const purgeNote = (id: string) => tx("notes", "readwrite", (s) => s.delete(id));

export const uid = () => crypto.randomUUID();
