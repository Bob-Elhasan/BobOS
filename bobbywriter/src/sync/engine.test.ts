import { describe, expect, it } from "vitest";
import { DriveClient } from "./drive";
import { syncNow, type SyncOptions } from "./engine";
import { FakeDrive, MemoryStore } from "./testing";
import type { SyncRecord } from "./types";

const note = (id: string, updatedAt: number, body = `body ${id}`, deletedAt: number | null = null): SyncRecord => ({
  id,
  kind: "text",
  body,
  folderId: null,
  notebookId: null,
  pinned: false,
  createdAt: 1,
  updatedAt,
  deletedAt,
});

function setup() {
  const server = new FakeDrive();
  const drive = new DriveClient({ getToken: async () => server.validToken, fetch: server.fetch, sleep: async () => {} });
  return { server, drive };
}

const bytes = async (b: Blob) => [...new Uint8Array(await b.arrayBuffer())];

describe("syncNow", () => {
  it("pushes everything on first sync and pulls it onto an empty second device", async () => {
    const { server, drive } = setup();
    const a = new MemoryStore();
    await a.put("notes", note("n1", 100));
    await a.put("folders", { id: "f1", name: "Work", parentId: null, updatedAt: 50, deletedAt: null });
    await a.put("notebooks", { id: "b1", name: "Ideas", color: "#00f", folderId: "f1", updatedAt: 60, deletedAt: null });

    expect(await syncNow(a, { drive })).toEqual({ pushed: 3, pulled: 0, blobsUp: 0, blobsDown: 0 });
    const file = server.byName("notes.n1.json")!;
    expect(file.appProperties.updatedAt).toBe("100");
    expect(JSON.parse(new TextDecoder().decode(file.data)).body).toBe("body n1");

    const b = new MemoryStore();
    expect(await syncNow(b, { drive })).toEqual({ pushed: 0, pulled: 3, blobsUp: 0, blobsDown: 0 });
    expect(await b.list("notes")).toEqual(await a.list("notes"));
    expect(await b.list("folders")).toEqual(await a.list("folders"));
    expect(await b.list("notebooks")).toEqual(await a.list("notebooks"));
  });

  it("is idempotent: a second run with no changes transfers nothing", async () => {
    const { server, drive } = setup();
    const a = new MemoryStore();
    await a.put("notes", note("n1", 100));
    await a.putBlob("img", "image/png", new Blob([new Uint8Array([1, 2, 3])]));
    await syncNow(a, { drive });
    const b = new MemoryStore();
    await syncNow(b, { drive });

    for (const store of [a, b]) {
      const before = server.transfers();
      const puts = store.puts;
      expect(await syncNow(store, { drive })).toEqual({ pushed: 0, pulled: 0, blobsUp: 0, blobsDown: 0 });
      expect(server.transfers()).toBe(before);
      expect(store.puts).toBe(puts);
    }
  });

  it("resolves conflicts by last write wins, in both directions", async () => {
    const { server, drive } = setup();
    const a = new MemoryStore();
    await a.put("notes", note("x", 100, "original"));
    await a.put("notes", note("y", 100, "original"));
    await syncNow(a, { drive });
    const b = new MemoryStore();
    await syncNow(b, { drive });

    // x: newer on A. y: newer on B, but A also edited y (older).
    await a.put("notes", note("x", 300, "A wins x"));
    await a.put("notes", note("y", 200, "A loses y"));
    await b.put("notes", note("x", 250, "B loses x"));
    await b.put("notes", note("y", 400, "B wins y"));

    expect(await syncNow(a, { drive })).toMatchObject({ pushed: 2, pulled: 0 });
    expect(await syncNow(b, { drive })).toMatchObject({ pushed: 1, pulled: 1 }); // pulls x, pushes y
    expect(await syncNow(a, { drive })).toMatchObject({ pushed: 0, pulled: 1 }); // pulls y

    for (const s of [a, b]) {
      expect(s.records.notes.get("x")!.body).toBe("A wins x");
      expect(s.records.notes.get("y")!.body).toBe("B wins y");
    }
    expect(server.byName("notes.y.json")!.appProperties.updatedAt).toBe("400");
    // Updates replace the file in place rather than creating duplicates.
    expect([...server.files.values()].filter((f) => f.name === "notes.x.json")).toHaveLength(1);
  });

  it("propagates tombstones and prefers them on equal updatedAt", async () => {
    const { server, drive } = setup();
    const a = new MemoryStore();
    await a.put("notes", note("n1", 100));
    await a.put("notes", note("n2", 100));
    await syncNow(a, { drive });
    const b = new MemoryStore();
    await syncNow(b, { drive });

    await a.put("notes", note("n1", 200, "body n1", 200)); // trashed on A
    await a.put("notes", note("n2", 300, "body n2", 300)); // trashed on A ...
    await b.put("notes", note("n2", 300, "edited on B")); // ... same ms as B's edit

    await syncNow(a, { drive });
    await syncNow(b, { drive });
    expect(b.records.notes.get("n1")!.deletedAt).toBe(200);
    expect(b.records.notes.get("n2")!.deletedAt).toBe(300);
    expect(server.byName("notes.n1.json")).toBeDefined(); // never hard-deleted remotely
    expect(server.byName("notes.n1.json")!.appProperties.deleted).toBe("1");
    expect(server.log.some((l) => l.startsWith("DELETE"))).toBe(false);
  });

  it("uploads local blobs and downloads missing ones", async () => {
    const { server, drive } = setup();
    const a = new MemoryStore();
    const audio = new Uint8Array(70_000).map((_, i) => (i * 7) % 256);
    await a.putBlob("aud1", "audio/webm", new Blob([audio], { type: "audio/webm" }));
    expect(await syncNow(a, { drive })).toMatchObject({ blobsUp: 1, blobsDown: 0 });
    expect(server.byName("blob.aud1")!.mimeType).toBe("audio/webm");

    const b = new MemoryStore();
    await b.putBlob("img1", "image/png", new Blob([new Uint8Array([9, 8, 7])]));
    expect(await syncNow(b, { drive })).toMatchObject({ blobsUp: 1, blobsDown: 1 });
    expect(b.blobs.get("aud1")!.type).toBe("audio/webm");
    expect(await bytes(b.blobs.get("aud1")!.data)).toEqual([...audio]);

    expect(await syncNow(a, { drive })).toMatchObject({ blobsUp: 0, blobsDown: 1 });
    expect(await bytes(a.blobs.get("img1")!.data)).toEqual([9, 8, 7]);
  });

  it("follows list pagination", async () => {
    const { server, drive } = setup();
    server.pageSize = 2;
    const a = new MemoryStore();
    for (let i = 0; i < 5; i++) await a.put("notes", note(`n${i}`, 10 + i));
    await syncNow(a, { drive });
    const b = new MemoryStore();
    expect(await syncNow(b, { drive })).toMatchObject({ pulled: 5 });
    expect(server.log.filter((l) => l === "LIST").length).toBeGreaterThanOrEqual(3);
  });

  it("reports progress", async () => {
    const { drive } = setup();
    const a = new MemoryStore();
    await a.put("notes", note("n1", 1));
    const phases: string[] = [];
    await syncNow(a, { drive, onProgress: (p) => phases.push(p.phase) });
    expect(phases[0]).toBe("listing");
    expect(phases).toContain("records");
    expect(phases.at(-1)).toBe("done");
  });
});

describe("syncNow with a passphrase", () => {
  const enc = (drive: DriveClient, passphrase?: string): SyncOptions => ({ drive, passphrase });

  it("round-trips records and blobs encrypted end to end", async () => {
    const { server, drive } = setup();
    const a = new MemoryStore();
    await a.put("notes", note("secret", 100, "my diary"));
    await a.putBlob("pic", "image/jpeg", new Blob([new Uint8Array([0xff, 0xd8, 0xff, 1, 2])]));
    await syncNow(a, enc(drive, "correct horse"));

    // Nothing readable on the server except updatedAt.
    const meta = JSON.parse(new TextDecoder().decode(server.byName("meta.json")!.data));
    expect(meta).toMatchObject({ v: 1, kdf: "PBKDF2-SHA256", iterations: 250_000 });
    const file = server.byName("notes.secret.json")!;
    expect(new TextDecoder().decode(file.data)).not.toContain("diary");
    expect(file.appProperties).toMatchObject({ updatedAt: "100", enc: "1" });
    expect([...server.byName("blob.pic")!.data.slice(0, 5)]).not.toEqual([0xff, 0xd8, 0xff, 1, 2]);

    const b = new MemoryStore();
    expect(await syncNow(b, enc(drive, "correct horse"))).toMatchObject({ pulled: 1, blobsDown: 1 });
    expect(b.records.notes.get("secret")!.body).toBe("my diary");
    expect(b.blobs.get("pic")!.type).toBe("image/jpeg");
    expect(await bytes(b.blobs.get("pic")!.data)).toEqual([0xff, 0xd8, 0xff, 1, 2]);

    // meta.json is reused, not recreated.
    await syncNow(a, enc(drive, "correct horse"));
    expect([...server.files.values()].filter((f) => f.name === "meta.json")).toHaveLength(1);
  });

  it("fails cleanly on a wrong or missing passphrase without writing locally", async () => {
    const { server, drive } = setup();
    const a = new MemoryStore();
    await a.put("notes", note("secret", 100));
    await a.putBlob("pic", "image/png", new Blob([new Uint8Array([1])]));
    await syncNow(a, enc(drive, "right"));

    const b = new MemoryStore();
    await b.put("notes", note("secret", 50, "stale local copy")); // a pull would overwrite this
    b.puts = 0;
    const filesBefore = JSON.stringify([...server.files.values()].map((f) => [f.name, f.appProperties]));
    await expect(syncNow(b, enc(drive, "wrong"))).rejects.toThrow(/Wrong sync passphrase/);
    await expect(syncNow(b, enc(drive))).rejects.toThrow(/encrypted.*passphrase/);
    expect(b.puts).toBe(0);
    expect(b.records.notes.get("secret")!.body).toBe("stale local copy");
    expect(JSON.stringify([...server.files.values()].map((f) => [f.name, f.appProperties]))).toBe(filesBefore);
  });
});
