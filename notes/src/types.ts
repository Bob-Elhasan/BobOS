export interface Note {
  id: string;
  body: string;
  folderId: string | null;
  pinned: boolean;
  createdAt: number;
  updatedAt: number;
  /** Tombstone for sync: set when moved to trash, cleared on restore. */
  deletedAt: number | null;
}

export interface Folder {
  id: string;
  name: string;
  updatedAt: number;
  deletedAt: number | null;
}
