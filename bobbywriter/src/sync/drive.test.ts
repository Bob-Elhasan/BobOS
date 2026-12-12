import { describe, expect, it } from "vitest";
import { DriveClient, DriveError } from "./drive";
import { FakeDrive } from "./testing";

describe("DriveClient", () => {
  it("retries once with a fresh token after a 401", async () => {
    const server = new FakeDrive();
    server.validToken = "new";
    const calls: (boolean | undefined)[] = [];
    const drive = new DriveClient({
      getToken: async (fresh) => {
        calls.push(fresh);
        return fresh ? "new" : "stale";
      },
      fetch: server.fetch,
    });
    const f = await drive.create("notes.a.json", new Blob(["{}"], { type: "application/json" }), { updatedAt: "1" });
    expect(f.name).toBe("notes.a.json");
    expect(calls).toEqual([false, true]);
  });

  it("gives up when the fresh token is rejected too", async () => {
    const server = new FakeDrive();
    const drive = new DriveClient({ getToken: async () => "bad", fetch: server.fetch });
    await expect(drive.list()).rejects.toMatchObject({ status: 401 });
  });

  it("backs off on 429/5xx and stops after 3 tries", async () => {
    const server = new FakeDrive();
    const waits: number[] = [];
    const drive = new DriveClient({ getToken: async () => server.validToken, fetch: server.fetch, sleep: async (ms) => void waits.push(ms) });

    server.failNext(429, 503);
    expect(await drive.list()).toEqual([]);
    expect(waits).toHaveLength(2);
    expect(waits[1]).toBeGreaterThan(waits[0]);

    server.failNext(500, 500, 500);
    const err = await drive.list().catch((e: unknown) => e);
    expect(err).toBeInstanceOf(DriveError);
    expect((err as DriveError).status).toBe(500);
  });

  it("downloads, updates and deletes files", async () => {
    const server = new FakeDrive();
    const drive = new DriveClient({ getToken: async () => server.validToken, fetch: server.fetch });
    const f = await drive.create("blob.x", new Blob([new Uint8Array([1, 2])], { type: "image/png" }));
    await drive.update(f.id, new Blob([new Uint8Array([3])], { type: "image/png" }), { type: "image/png" });
    expect([...new Uint8Array(await (await drive.download(f.id)).arrayBuffer())]).toEqual([3]);
    await drive.remove(f.id);
    expect(await drive.list()).toEqual([]);
  });
});
