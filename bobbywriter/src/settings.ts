// Settings sheet: Google Drive sync, backups, app info.
import { icon } from "./icons";
import { sheet } from "./dialogs";
import { downloadModel, modelReady, type HwLang } from "./media/ocr";
import { indexOn, setIndexOn } from "./smart/indexer";
import { isNative, saveFile } from "./native";
import { openStylus } from "./stylus-ui";
import { LAST_SYNC_AT, localStore, takeConflicts } from "./store-adapter";
import { AuthRequiredError, DriveClient, GoogleAuth, exportBackup, importBackup, syncNow } from "./sync";

const K = { client: "bobbywriter.clientId", pass: "bobbywriter.passphrase", auto: "bobbywriter.autoSync", last: "bobbywriter.lastSync" };
const auth = new GoogleAuth();
let busy = false;
let timer = 0;
let onSynced: () => void = () => {};

const clientId = () => localStorage.getItem(K.client)?.trim() ?? "";
const autoOn = () => localStorage.getItem(K.auto) === "1";

/** What the sync pill in the sidebar shows. */
export type SyncState = "off" | "idle" | "syncing" | "ok" | "error" | "signin";
export const syncInfo = { state: (clientId() ? "idle" : "off") as SyncState, at: Number(localStorage.getItem(LAST_SYNC_AT) ?? 0), msg: "" };
const announce = (state: SyncState, msg = "") => {
  syncInfo.state = state;
  syncInfo.msg = msg;
  dispatchEvent(new Event("bw-sync"));
};

/** Run a sync. interactive=false never shows a sign-in window. */
export async function runSync(interactive: boolean): Promise<string> {
  if (busy) return "A sync is already running";
  const id = clientId();
  if (!id) { announce("off"); return "Add your Google OAuth client ID in Settings first"; }
  busy = true;
  announce("syncing");
  try {
    auth.configure(id);
    const getToken = auth.tokenProvider();
    if (interactive) await auth.getToken(true);
    const drive = new DriveClient({ getToken });
    const r = await syncNow(localStore, { drive, passphrase: localStorage.getItem(K.pass) || undefined });
    const copies = takeConflicts();
    const msg = `Synced: ${r.pushed} up, ${r.pulled} down, ${r.blobsUp + r.blobsDown} files${copies ? `. ${copies} page${copies > 1 ? "s were" : " was"} edited on two devices, so this device's version was kept as a conflict copy` : ""}`;
    localStorage.setItem(K.last, `${new Date().toLocaleString()} · ${msg}`);
    syncInfo.at = Date.now();
    localStorage.setItem(LAST_SYNC_AT, String(syncInfo.at));
    if (r.pulled || r.blobsDown || copies) onSynced();
    announce("ok", msg);
    return msg;
  } catch (e) {
    if (e instanceof AuthRequiredError) { announce("signin", "Sign in to Google to sync"); return "Sign in to Google to sync"; }
    const msg = `Sync failed: ${(e as Error).message}`;
    announce("error", msg);
    return msg;
  } finally {
    busy = false;
  }
}

/** Start background sync if the user turned it on. Calls back when remote changes arrived. */
export function startAutoSync(changed: () => void) {
  onSynced = changed;
  clearInterval(timer);
  if (!autoOn() || !clientId()) return;
  timer = window.setInterval(() => void runSync(false), 5 * 60_000);
  setTimeout(() => void runSync(false), 3000);
  if (!listening) {
    listening = true;
    // Push when the app goes to the background; pull when it comes back or the network returns.
    document.addEventListener("visibilitychange", () => { if (autoOn() && clientId()) void runSync(false); });
    addEventListener("online", () => { if (autoOn() && clientId()) void runSync(false); });
    // Soon after edits stop, so another device sees them without waiting five minutes.
    addEventListener("bw-edited", () => {
      if (!autoOn() || !clientId()) return;
      clearTimeout(soon);
      soon = window.setTimeout(() => void runSync(false), 45_000);
    });
  }
}
let listening = false;
let soon = 0;

export function openSettings(changed: () => void) {
  const s = sheet({ title: "Settings", sub: "Sync, backup, stylus and app info", cls: "settings" });
  const wrap = s.el;
  const draw = (status = "") => {
    const keep = s.body.scrollTop;
    s.body.innerHTML = `
      <div class="sec first">
        <h4>Google Drive sync and backup</h4>
        <p class="hint">Notes sync through a hidden app folder in your own Google Drive, so every device you sign in on gets the same library. The app can only see that folder, not the rest of your Drive.</p>
        <details class="howto" ${clientId() ? "" : "open"}><summary>One-time setup: get a client ID (about 5 minutes)</summary>
          <ol>
            <li>On a computer, open <b>console.cloud.google.com</b> and create a project called BobbyWriter.</li>
            <li>APIs and Services, Library: turn on <b>Google Drive API</b>.</li>
            <li>OAuth consent screen: External, app name BobbyWriter, your email. Add the scope <code>drive.appdata</code> and add your own Google account under <b>Test users</b>.</li>
            <li>Credentials, Create credentials, OAuth client ID:
              <ul>
                <li>${isNative() ? "<b>For this Android app:</b> type <b>iOS</b>, bundle ID <code>com.bobbywriter.app</code>." : "<b>For this web app:</b> type <b>Web application</b>, and add <code>" + location.origin + "</code> under Authorized JavaScript origins."}</li>
                <li>${isNative() ? "For the web version, make a second one of type Web application." : "For the Android app, make a second one of type iOS with bundle ID <code>com.bobbywriter.app</code>."}</li>
              </ul></li>
            <li>Copy the client ID (ends in <code>apps.googleusercontent.com</code>), paste it below, then tap Sign in and sync.</li>
          </ol>
          <p class="hint">The client ID is not a password. Paste it on each device once.</p>
        </details>
        <label>OAuth client ID <input data-k="client" value="${clientId()}" placeholder="1234-abc.apps.googleusercontent.com"></label>
        <label>Encryption passphrase (optional) <input data-k="pass" type="password" value="${localStorage.getItem(K.pass) ?? ""}" placeholder="Leave empty for no encryption"></label>
        <p class="hint">With a passphrase, notes are encrypted on this device before upload. Use the same passphrase on every device. If you lose it, the synced copy cannot be read.</p>
        <label class="row"><input type="checkbox" data-k="auto" ${autoOn() ? "checked" : ""}> Sync automatically: shortly after you stop editing, when the app opens or goes to the background, and every 5 minutes</label>
        <div class="seg"><button data-a="sync" class="primary">${auth.isSignedIn() ? "Sync now" : "Sign in and sync"}</button><button data-a="signout">Sign out</button></div>
        <p class="status">${status || localStorage.getItem(K.last) || "Not synced yet"}</p>
      </div>
      <div class="sec">
        <h4>Stylus</h4>
        <p class="hint">Palm rejection, scribble to erase, the quick tools ring, teaching pencil gestures like double-tap, and Pen Lab.</p>
        <div class="seg"><button data-a="stylus">${icon("stylus")} Stylus settings and Pen Lab</button></div>
      </div>
      <div class="sec">
        <h4>Searchable handwriting</h4>
        ${isNative() ? `
        <p class="hint">While the app is idle, it reads your handwriting on this device so search finds it and untitled pages get a title from their first line. Nothing leaves the tablet.</p>
        <label class="row"><input type="checkbox" data-idx ${indexOn() ? "checked" : ""}> Read my handwriting in the background</label>
        <div class="models"><span class="hint" data-model="en">English: checking…</span><span class="hint" data-model="ar">العربية: checking…</span></div>
        <div class="seg"><button data-dl="en">Get English model</button><button data-dl="ar">Get Arabic model</button></div>`
        : `<p class="hint">In the Android app, handwriting is read in the background so search finds it. In the browser, use Convert to text on a selection.</p>`}
      </div>
      <div class="sec">
        <h4>Backup file</h4>
        <p class="hint">A single file with every page, recording, image and PDF. Import merges it: newer pages on this device are kept.</p>
        <div class="seg"><button data-a="export">Export backup</button><button data-a="import">Import backup</button></div>
        <input type="file" accept="application/json,.json" hidden>
      </div>
      <div class="sec">
        <h4>About</h4>
        <p class="hint">BobbyWriter runs as an installable web app (PWA) and as an Android APK built by GitHub Actions. Your notes live on this device first.</p>
      </div>`;
    s.body.scrollTop = keep;
    void models();
  };
  const models = async () => {
    for (const l of ["en", "ar"] as HwLang[]) {
      const el = s.body.querySelector(`[data-model="${l}"]`);
      if (!el) continue;
      const ok = await modelReady(l);
      el.textContent = `${l === "en" ? "English" : "العربية"}: ${ok ? "ready" : "not downloaded"}`;
      el.classList.toggle("ok", ok);
      const b = s.body.querySelector<HTMLButtonElement>(`[data-dl="${l}"]`);
      if (b) b.hidden = ok;
    }
  };
  draw();
  wrap.addEventListener("change", (e) => {
    const el = e.target as HTMLInputElement;
    const k = el.dataset.k as keyof typeof K | undefined;
    if (el.hasAttribute("data-idx")) { setIndexOn(el.checked); if (el.checked) dispatchEvent(new Event("bw-reindex")); return; }
    if (!k) return;
    if (k === "auto") { localStorage.setItem(K.auto, el.checked ? "1" : "0"); startAutoSync(changed); }
    else localStorage.setItem(K[k], el.value.trim());
    if (k === "client") announce(clientId() ? "idle" : "off");
  });
  wrap.addEventListener("click", async (e) => {
    const b = (e.target as HTMLElement).closest<HTMLElement>("button");
    if (b?.dataset.dl) {
      const l = b.dataset.dl as HwLang;
      (b as HTMLButtonElement).disabled = true;
      b.textContent = "Downloading (about 20 MB)…";
      try { await downloadModel(l); dispatchEvent(new Event("bw-reindex")); } catch (err) { b.textContent = `Failed: ${(err as Error).message}`; return; }
      return void models();
    }
    const a = b?.dataset.a;
    if (a === "sync") { draw("Syncing…"); draw(await runSync(true)); changed(); }
    else if (a === "stylus") { s.close(); openStylus(); }
    else if (a === "signout") { await auth.signOut(); draw("Signed out"); }
    else if (a === "export") {
      draw("Preparing backup…");
      const blob = await exportBackup(localStore);
      await saveFile(`bobbywriter-backup-${new Date().toISOString().slice(0, 10)}.json`, blob);
      draw("Backup saved");
    } else if (a === "import") wrap.querySelector<HTMLInputElement>('input[type="file"]')!.click();
  });
  wrap.addEventListener("change", async (e) => {
    const el = e.target as HTMLInputElement;
    if (el.type !== "file" || !el.files?.[0]) return;
    try {
      const r = await importBackup(localStore, el.files[0]);
      draw(`Imported ${r.records} items and ${r.blobs} files`);
      changed();
    } catch (err) {
      draw(`Import failed: ${(err as Error).message}`);
    }
  });
}
