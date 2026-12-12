// Connects the sync module to IndexedDB.
import { getBlob, listBlobIds, loadFolders, loadNotebooks, loadNotes, putBlob, saveFolder, saveNote, saveNotebook } from "./db";
import type { Kind, LocalStore, SyncRecord } from "./sync";
import type { Folder, Note, Notebook } from "./types";

export const localStore: LocalStore = {
  async list(kind: Kind) {
    const all = kind === "notes" ? await loadNotes() : kind === "folders" ? await loadFolders() : await loadNotebooks();
    return all as unknown as SyncRecord[];
  },
  async put(kind: Kind, rec: SyncRecord) {
    if (kind === "notes") await saveNote(rec as unknown as Note);
    else if (kind === "folders") await saveFolder(rec as unknown as Folder);
    else await saveNotebook(rec as unknown as Notebook);
  },
  listBlobIds,
  async getBlob(id) {
    const b = await getBlob(id);
    return b ? { type: b.type, data: b.data } : undefined;
  },
  async putBlob(id, type, data) {
    await putBlob(id, type, data);
  },
};
