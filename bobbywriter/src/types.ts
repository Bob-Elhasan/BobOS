import type { InkDoc } from "./ink/doc";

export type PageKind = "text" | "ink";

/** A page: a Markdown note or a freeform ink canvas. Lives in a notebook, a folder, or the library root. */
export interface Note {
  id: string;
  kind: PageKind;
  body: string;
  ink?: InkDoc;
  /** Optional name; text pages derive theirs from the first line. */
  title?: string;
  folderId: string | null;
  notebookId: string | null;
  pinned: boolean;
  createdAt: number;
  updatedAt: number;
  /** Tombstone for sync: set when moved to trash, cleared on restore. */
  deletedAt: number | null;
}

export interface Folder {
  id: string;
  name: string;
  parentId: string | null;
  updatedAt: number;
  deletedAt: number | null;
}

export interface Notebook {
  id: string;
  name: string;
  color: string;
  folderId: string | null;
  updatedAt: number;
  deletedAt: number | null;
}
