// Minimal Google Drive v3 REST client, restricted to the hidden per-app
// `appDataFolder` (scope drive.appdata). Plain fetch, no SDK.

export const DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata";

const API = "https://www.googleapis.com/drive/v3/files";
const UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";
const FILE_FIELDS = "id,name,modifiedTime,appProperties";
const MAX_TRIES = 3;

export interface DriveFile {
  id: string;
  name: string;
  modifiedTime?: string;
  appProperties?: Record<string, string>;
}

/** What the sync engine needs from Drive; DriveClient is the real one. */
export interface DriveApi {
  list(): Promise<DriveFile[]>;
  download(id: string): Promise<Blob>;
  create(name: string, data: Blob, appProperties?: Record<string, string>): Promise<DriveFile>;
  update(id: string, data: Blob, appProperties?: Record<string, string>): Promise<DriveFile>;
  remove(id: string): Promise<void>;
}

export interface DriveClientOptions {
  /** Returns an access token; `fresh` is true after a 401, so drop any cached token. */
  getToken: (fresh?: boolean) => Promise<string>;
  fetch?: typeof fetch;
  /** Injectable for tests; defaults to setTimeout. */
  sleep?: (ms: number) => Promise<void>;
}

export class DriveError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
    this.name = "DriveError";
  }
}

export class DriveClient implements DriveApi {
  private readonly fetchFn: typeof fetch;
  private readonly sleep: (ms: number) => Promise<void>;

  constructor(private readonly opts: DriveClientOptions) {
    // Bind so the browser's fetch is not called with a foreign `this`.
    this.fetchFn = opts.fetch ?? globalThis.fetch.bind(globalThis);
    this.sleep = opts.sleep ?? ((ms) => new Promise((r) => setTimeout(r, ms)));
  }

  /** All files in appDataFolder, following nextPageToken. */
  async list(): Promise<DriveFile[]> {
    const files: DriveFile[] = [];
    let pageToken: string | undefined;
    do {
      const q = new URLSearchParams({
        spaces: "appDataFolder",
        pageSize: "1000",
        fields: `nextPageToken,files(${FILE_FIELDS})`,
      });
      if (pageToken) q.set("pageToken", pageToken);
      const res = await this.request(`${API}?${q}`, { method: "GET" });
      const body = (await res.json()) as { files?: DriveFile[]; nextPageToken?: string };
      files.push(...(body.files ?? []));
      pageToken = body.nextPageToken;
    } while (pageToken);
    return files;
  }

  async download(id: string): Promise<Blob> {
    const res = await this.request(`${API}/${encodeURIComponent(id)}?alt=media`, { method: "GET" });
    return res.blob();
  }

  async create(name: string, data: Blob, appProperties?: Record<string, string>): Promise<DriveFile> {
    const meta = { name, parents: ["appDataFolder"], mimeType: mimeOf(data), appProperties };
    return this.upload("POST", `${UPLOAD}?uploadType=multipart&fields=${FILE_FIELDS}`, meta, data);
  }

  async update(id: string, data: Blob, appProperties?: Record<string, string>): Promise<DriveFile> {
    const meta = { mimeType: mimeOf(data), appProperties };
    return this.upload("PATCH", `${UPLOAD}/${encodeURIComponent(id)}?uploadType=multipart&fields=${FILE_FIELDS}`, meta, data);
  }

  async remove(id: string): Promise<void> {
    await this.request(`${API}/${encodeURIComponent(id)}`, { method: "DELETE" });
  }

  private async upload(method: string, url: string, meta: object, data: Blob): Promise<DriveFile> {
    const boundary = "bw" + Math.random().toString(36).slice(2) + Date.now().toString(36);
    // multipart/related: JSON metadata part, then the media part.
    const body = new Blob([
      `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(meta)}\r\n`,
      `--${boundary}\r\nContent-Type: ${mimeOf(data)}\r\n\r\n`,
      data,
      `\r\n--${boundary}--`,
    ]);
    const res = await this.request(url, {
      method,
      headers: { "Content-Type": `multipart/related; boundary=${boundary}` },
      body,
    });
    return (await res.json()) as DriveFile;
  }

  /**
   * Sends one request with auth. A 401 gets one retry with a fresh token;
   * 429 and 5xx get up to MAX_TRIES attempts with exponential backoff.
   */
  private async request(url: string, init: RequestInit): Promise<Response> {
    let token = await this.opts.getToken(false);
    let refreshed = false;
    for (let attempt = 1; ; attempt++) {
      const headers = new Headers(init.headers);
      headers.set("Authorization", `Bearer ${token}`);
      const res = await this.fetchFn(url, { ...init, headers });
      if (res.ok) return res;

      if (res.status === 401 && !refreshed) {
        refreshed = true;
        token = await this.opts.getToken(true);
        attempt--; // the auth retry does not use up a backoff try
        continue;
      }
      if ((res.status === 429 || res.status >= 500) && attempt < MAX_TRIES) {
        const retryAfter = Number(res.headers.get("Retry-After"));
        const wait = retryAfter > 0 ? retryAfter * 1000 : 500 * 2 ** (attempt - 1) + Math.random() * 250;
        await this.sleep(wait);
        continue;
      }
      const detail = await res.text().catch(() => "");
      throw new DriveError(res.status, `Google Drive request failed (${res.status}): ${detail.slice(0, 300)}`);
    }
  }
}

const mimeOf = (b: Blob) => b.type || "application/octet-stream";
