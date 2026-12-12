import { describe, expect, it } from "vitest";
import { exportBackup, importBackup } from "./backup";
import { MemoryStore } from "./testing";

describe("backup", () => {
  it("round-trips records and blobs and never clobbers newer local data", async () => {
    const src = new MemoryStore();
    await src.put("notes", { id: "a", body: "old a", updatedAt: 100, deletedAt: null });
    await src.put("notes", { id: "b", body: "backup b", updatedAt: 500, deletedAt: null });
    await src.put("folders", { id: "f", name: "F", parentId: null, updatedAt: 10, deletedAt: null });
    await src.put("notebooks", { id: "nb", name: "NB", color: "#fff", folderId: null, updatedAt: 10, deletedAt: 20 });
    const pdf = new Uint8Array(100_000).map((_, i) => i % 251);
    await src.putBlob("page1", "image/png", new Blob([pdf], { type: "image/png" }));

    const file = await exportBackup(src);
    const parsed = JSON.parse(await file.text());
    expect(parsed).toMatchObject({ format: "bobbywriter-backup", version: 1 });

    // Fresh device: everything comes back.
    const empty = new MemoryStore();
    expect(await importBackup(empty, file)).toEqual({ records: 4, blobs: 1 });
    expect(await empty.list("notebooks")).toEqual(await src.list("notebooks"));
    expect(empty.blobs.get("page1")!.type).toBe("image/png");
    expect([...new Uint8Array(await empty.blobs.get("page1")!.data.arrayBuffer())]).toEqual([...pdf]);

    // Device with newer "a" and older "b": only "b" is replaced.
    const dst = new MemoryStore();
    await dst.put("notes", { id: "a", body: "newer local a", updatedAt: 900, deletedAt: null });
    await dst.put("notes", { id: "b", body: "stale b", updatedAt: 400, deletedAt: null });
    await dst.putBlob("page1", "image/png", new Blob([new Uint8Array([1])]));
    expect(await importBackup(dst, file)).toEqual({ records: 3, blobs: 0 });
    expect(dst.records.notes.get("a")!.body).toBe("newer local a");
    expect(dst.records.notes.get("b")!.body).toBe("backup b");

    // Importing again changes nothing.
    expect(await importBackup(dst, file)).toEqual({ records: 0, blobs: 0 });
  });

  it("rejects files that are not backups", async () => {
    const s = new MemoryStore();
    await expect(importBackup(s, new Blob(["nope"]))).rejects.toThrow(/not a BobbyWriter backup/);
    await expect(importBackup(s, new Blob(['{"format":"x"}']))).rejects.toThrow(/not a BobbyWriter backup/);
    expect(s.puts).toBe(0);
  });
});
