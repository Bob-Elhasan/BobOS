// Connects the sync module to IndexedDB.
import { getBlob, listBlobIds, loadFolders, loadNotebooks, loadNotes, putBlob, saveFolder, saveNote, saveNotebook, uid } from "./db";
import { conflictCopy } from "./sync/conflict";
import { spaceKey } from "./spaces";
import type { Kind, LocalStore, SyncRecord } from "./sync";
import type { Folder, Note, Notebook } from "./types";

/** When the last sync finished (ms), for conflict copies. */
export const LAST_SYNC_AT = "bobbywriter.lastSyncAt";
let conflicts = 0;
/** Conflict copies made since the last call. */
export const takeConflicts = () => { const n = conflicts; conflicts = 0; return n; };

export const localStore: LocalStore = {
  async list(kind: Kind) {
    const all = kind === "notes" ? await loadNotes() : kind === "folders" ? await loadFolders() : await loadNotebooks();
    return all as unknown as SyncRecord[];
  },
  async put(kind: Kind, rec: SyncRecord) {
    if (kind === "notes") {
      const incoming = rec as unknown as Note;
      const local = (await loadNotes()).find((n) => n.id === incoming.id);
      const copy = conflictCopy(local, incoming, Number(localStorage.getItem(spaceKey(LAST_SYNC_AT)) ?? 0), uid(), Date.now());
      if (copy) { await saveNote(copy); conflicts++; }
      // This device's handwriting index stays valid if the ink did not change.
      if (local?.autoKey && !incoming.autoKey) Object.assign(incoming, { autoText: local.autoText, autoKey: local.autoKey });
      await saveNote(incoming);
    }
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
