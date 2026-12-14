import { describe, expect, it } from "vitest";
import { conflictCopy } from "./conflict";
import type { Note } from "../types";

const note = (p: Partial<Note>): Note => ({ id: "a", kind: "text", body: "# Hi\nlocal", folderId: null, notebookId: null, pinned: false, createdAt: 1, updatedAt: 100, deletedAt: null, ...p });

describe("conflict copies", () => {
  it("keeps a local edit made since the last sync", () => {
    const c = conflictCopy(note({ updatedAt: 200 }), note({ body: "# Hi\nremote", updatedAt: 300 }), 150, "b", 999)!;
    expect(c.id).toBe("b");
    expect(c.body).toBe("# Hi (conflict copy)\nlocal");
    expect(c.updatedAt).toBe(999);
  });
  it("names ink copies by title", () => {
    const c = conflictCopy(note({ kind: "ink", title: "Sketch", updatedAt: 200, ink: { strokes: [1] } as never }), note({ kind: "ink", title: "Sketch", updatedAt: 300, ink: { strokes: [] } as never }), 150, "b", 999)!;
    expect(c.title).toBe("Sketch (conflict copy)");
  });
  it("skips when nothing was at risk", () => {
    expect(conflictCopy(note({ updatedAt: 120 }), note({ body: "x", updatedAt: 300 }), 150, "b", 9)).toBeNull(); // not edited here since sync
    expect(conflictCopy(note({ updatedAt: 200 }), note({ updatedAt: 300 }), 150, "b", 9)).toBeNull(); // same content
    expect(conflictCopy(note({ updatedAt: 200 }), note({ body: "x", updatedAt: 300 }), 0, "b", 9)).toBeNull(); // never synced
    expect(conflictCopy(note({ updatedAt: 200 }), note({ body: "x", updatedAt: 300, deletedAt: 300 }), 150, "b", 9)).toBeNull(); // remote delete
    expect(conflictCopy(undefined, note({}), 150, "b", 9)).toBeNull();
  });
});
