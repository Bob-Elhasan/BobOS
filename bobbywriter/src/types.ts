import type { InkDoc } from "./ink/doc";
import type { Recording } from "./media/audio";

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
  /** Color label (Finder style): red, orange, yellow, green, blue, purple or gray. */
  label?: string;
  createdAt: number;
  updatedAt: number;
  /** Tombstone for sync: set when moved to trash, cleared on restore. */
  deletedAt: number | null;
  /** Voice recordings attached to the page. */
  audio?: Recording[];
  /** Text recognized from the handwriting, used by search. */
  ocrText?: string;
  /** Text the background handwriting index read from this page (this device only). */
  autoText?: string;
  /** Fingerprint of the ink that autoText was read from. */
  autoKey?: string;
  /** Set on the tombstone left behind when a page moves to another space (kept out of the trash). */
  movedOut?: boolean;
}

export interface Folder {
  id: string;
  name: string;
  parentId: string | null;
  updatedAt: number;
  deletedAt: number | null;
  /** Folder cover: a color and a texture shared with notebook covers. */
  color?: string;
  cover?: string;
}

export interface Notebook {
  id: string;
  name: string;
  color: string;
  /** Cover pattern: plain, leather, linen, dots, stripes. */
  cover?: string;
  /** Position among its folder's notebook tabs. */
  order?: number;
  folderId: string | null;
  updatedAt: number;
  deletedAt: number | null;
}
