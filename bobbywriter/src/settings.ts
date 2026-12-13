// Settings sheet: Google Drive sync, backups, app info.
import { icon } from "./icons";
import { isNative, saveFile } from "./native";
import { openStylus } from "./stylus-ui";
import { localStore } from "./store-adapter";
import { AuthRequiredError, DriveClient, GoogleAuth, exportBackup, importBackup, syncNow } from "./sync";

const K = { client: "bobbywriter.clientId", pass: "bobbywriter.passphrase", auto: "bobbywriter.autoSync", last: "bobbywriter.lastSync" };
const auth = new GoogleAuth();
let busy = false;
let timer = 0;
let onSynced: () => void = () => {};

const clientId = () => localStorage.getItem(K.client)?.trim() ?? "";
const autoOn = () => localStorage.getItem(K.auto) === "1";

/** Run a sync. interactive=false never shows a sign-in window. */
export async function runSync(interactive: boolean): Promise<string> {
  if (busy) return "A sync is already running";
  const id = clientId();
  if (!id) return "Add your Google OAuth client ID in Settings first";
  busy = true;
  try {
    auth.configure(id);
    const getToken = auth.tokenProvider();
    if (interactive) await auth.getToken(true);
    const drive = new DriveClient({ getToken });
    const r = await syncNow(localStore, { drive, passphrase: localStorage.getItem(K.pass) || undefined });
    const msg = `Synced: ${r.pushed} up, ${r.pulled} down, ${r.blobsUp + r.blobsDown} files`;
    localStorage.setItem(K.last, `${new Date().toLocaleString()} · ${msg}`);
    if (r.pulled || r.blobsDown) onSynced();
    return msg;
  } catch (e) {
    if (e instanceof AuthRequiredError) return "Sign in to Google to sync";
    return `Sync failed: ${(e as Error).message}`;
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
  document.addEventListener("visibilitychange", () => { if (document.visibilityState === "hidden" && autoOn()) void runSync(false); });
}

export function openSettings(changed: () => void) {
  const wrap = document.createElement("div");
  wrap.className = "modal";
  const draw = (status = "") => {
    wrap.innerHTML = `<div class="sheet settings">
      <h3>Settings</h3>
      <div class="sec">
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
        <label class="row"><input type="checkbox" data-k="auto" ${autoOn() ? "checked" : ""}> Sync automatically every 5 minutes and when the app goes to the background</label>
        <div class="seg"><button data-a="sync" class="primary">${auth.isSignedIn() ? "Sync now" : "Sign in and sync"}</button><button data-a="signout">Sign out</button></div>
        <p class="status">${status || localStorage.getItem(K.last) || "Not synced yet"}</p>
      </div>
      <div class="sec">
        <h4>Stylus</h4>
        <p class="hint">Palm rejection, scribble to erase, the quick tools ring, teaching pencil gestures like double-tap, and Pen Lab.</p>
        <div class="seg"><button data-a="stylus">${icon("stylus")} Stylus settings and Pen Lab</button></div>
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
      </div>
      <button class="cancel">Close</button></div>`;
  };
  draw();
  document.body.appendChild(wrap);
  wrap.addEventListener("change", (e) => {
    const el = e.target as HTMLInputElement;
    const k = el.dataset.k as keyof typeof K | undefined;
    if (!k) return;
    if (k === "auto") { localStorage.setItem(K.auto, el.checked ? "1" : "0"); startAutoSync(changed); }
    else localStorage.setItem(K[k], el.value.trim());
  });
  wrap.addEventListener("click", async (e) => {
    const b = (e.target as HTMLElement).closest<HTMLElement>("button");
    if (e.target === wrap || b?.classList.contains("cancel")) return wrap.remove();
    const a = b?.dataset.a;
    if (a === "sync") { draw("Syncing…"); draw(await runSync(true)); changed(); }
    else if (a === "stylus") { wrap.remove(); openStylus(); }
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
