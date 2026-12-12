// Test doubles: an in-memory LocalStore and a fake Drive v3 server that
// sits behind an injectable fetch, so tests exercise the real DriveClient.

import type { Kind, LocalStore, SyncRecord } from "./types";

export class MemoryStore implements LocalStore {
  records: Record<Kind, Map<string, SyncRecord>> = { notes: new Map(), folders: new Map(), notebooks: new Map() };
  blobs = new Map<string, { type: string; data: Blob }>();
  puts = 0;

  async list(kind: Kind) {
    return [...this.records[kind].values()].map((r) => structuredClone(r));
  }
  async put(kind: Kind, rec: SyncRecord) {
    this.puts++;
    this.records[kind].set(rec.id, structuredClone(rec));
  }
  async listBlobIds() {
    return [...this.blobs.keys()];
  }
  async getBlob(id: string) {
    return this.blobs.get(id);
  }
  async putBlob(id: string, type: string, data: Blob) {
    this.puts++;
    this.blobs.set(id, { type, data });
  }
}

interface FakeFile {
  id: string;
  name: string;
  modifiedTime: string;
  appProperties: Record<string, string>;
  mimeType: string;
  data: Uint8Array;
}

export class FakeDrive {
  files = new Map<string, FakeFile>();
  log: string[] = [];
  /** Token the server accepts; requests with any other one get 401. */
  validToken = "token-1";
  pageSize = 1000;
  private failures: number[] = [];
  private nextId = 1;
  private clock = Date.UTC(2026, 0, 1);

  /** Make the next requests fail with these statuses, in order. */
  failNext(...statuses: number[]) {
    this.failures.push(...statuses);
  }

  /** Number of logged requests that moved data (uploads and downloads). */
  transfers() {
    return this.log.filter((l) => l.startsWith("POST") || l.startsWith("PATCH") || l.startsWith("DOWNLOAD")).length;
  }

  byName(name: string) {
    return [...this.files.values()].find((f) => f.name === name);
  }

  fetch: typeof fetch = async (input, init) => {
    const url = new URL(String(input));
    const method = init?.method ?? "GET";
    const auth = new Headers(init?.headers).get("Authorization");
    if (auth !== `Bearer ${this.validToken}`) return json({ error: "unauthorized" }, 401);
    const fail = this.failures.shift();
    if (fail) return json({ error: "injected" }, fail);

    const upload = url.pathname.startsWith("/upload/drive/v3/files");
    const id = decodeURIComponent(url.pathname.split("/files")[1]?.replace(/^\//, "") ?? "");

    if (method === "GET" && !id) {
      this.log.push("LIST");
      if (url.searchParams.get("spaces") !== "appDataFolder") return json({ error: "space" }, 400);
      const all = [...this.files.values()];
      const start = Number(url.searchParams.get("pageToken") ?? 0);
      const page = all.slice(start, start + this.pageSize);
      const next = start + this.pageSize < all.length ? String(start + this.pageSize) : undefined;
      return json({ files: page.map(meta), nextPageToken: next });
    }
    if (method === "GET" && url.searchParams.get("alt") === "media") {
      this.log.push(`DOWNLOAD ${id}`);
      const f = this.files.get(id);
      return f ? new Response(new Blob([new Uint8Array(f.data)], { type: f.mimeType })) : json({ error: "nf" }, 404);
    }
    if (method === "DELETE") {
      this.log.push(`DELETE ${id}`);
      return this.files.delete(id) ? new Response(null, { status: 204 }) : json({ error: "nf" }, 404);
    }
    if (upload && (method === "POST" || method === "PATCH")) {
      if (url.searchParams.get("uploadType") !== "multipart") return json({ error: "type" }, 400);
      const ct = new Headers(init?.headers).get("Content-Type") ?? "";
      const boundary = /boundary=(.+)$/.exec(ct)?.[1];
      if (!boundary) return json({ error: "boundary" }, 400);
      const { metadata, media } = parseMultipart(new Uint8Array(await new Response(init?.body).arrayBuffer()), boundary);
      this.clock += 1000;
      if (method === "POST") {
        this.log.push(`POST ${metadata.name}`);
        if (JSON.stringify(metadata.parents) !== '["appDataFolder"]') return json({ error: "parents" }, 400);
        const f: FakeFile = {
          id: `f${this.nextId++}`,
          name: metadata.name,
          modifiedTime: new Date(this.clock).toISOString(),
          appProperties: metadata.appProperties ?? {},
          mimeType: metadata.mimeType ?? "application/octet-stream",
          data: media,
        };
        this.files.set(f.id, f);
        return json(meta(f));
      }
      const f = this.files.get(id);
      if (!f) return json({ error: "nf" }, 404);
      this.log.push(`PATCH ${f.name}`);
      Object.assign(f, {
        data: media,
        modifiedTime: new Date(this.clock).toISOString(),
        appProperties: { ...f.appProperties, ...metadata.appProperties },
        mimeType: metadata.mimeType ?? f.mimeType,
      });
      return json(meta(f));
    }
    return json({ error: "route" }, 404);
  };
}

const meta = (f: FakeFile) => ({ id: f.id, name: f.name, modifiedTime: f.modifiedTime, appProperties: f.appProperties });
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

interface UploadMeta {
  name: string;
  parents?: string[];
  mimeType?: string;
  appProperties?: Record<string, string>;
}

/** Splits a two-part multipart/related body into JSON metadata and raw media bytes. */
function parseMultipart(bytes: Uint8Array, boundary: string): { metadata: UploadMeta; media: Uint8Array } {
  const find = (needle: string, from: number) => {
    const n = new TextEncoder().encode(needle);
    outer: for (let i = from; i <= bytes.length - n.length; i++) {
      for (let j = 0; j < n.length; j++) if (bytes[i + j] !== n[j]) continue outer;
      return i;
    }
    throw new Error(`multipart: ${JSON.stringify(needle)} not found`);
  };
  const h1 = find("\r\n\r\n", 0) + 4;
  const p2 = find(`\r\n--${boundary}\r\n`, h1);
  const metadata = JSON.parse(new TextDecoder().decode(bytes.slice(h1, p2))) as UploadMeta;
  const h2 = find("\r\n\r\n", p2 + 2) + 4;
  const end = find(`\r\n--${boundary}--`, h2);
  return { metadata, media: bytes.slice(h2, end) };
}
