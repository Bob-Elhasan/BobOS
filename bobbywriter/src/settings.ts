// Settings sheet: spaces, Google Drive sync, backups, app info.
// Sync settings and the Google sign-in belong to the active space; only the
// OAuth client ID is shared by all spaces.
import { allDayAt, remindersOn, setAllDayAt, setRemindersOn } from "./tasks/reminders";
import { quickKind, setQuickKind, type QuickKind } from "./quick";
import { pinWidget } from "./widget";
import { fullPref, setFullPref, type FullPref } from "./screen";
import { darkPaper, setDarkPaper, setThemePref, themePref, type ThemePref } from "./theme";
import { icon } from "./icons";
import { sheet } from "./dialogs";
import { downloadModel, modelReady, type HwLang } from "./media/ocr";
import { indexOn, setIndexOn } from "./smart/indexer";
import { isNative, saveFile } from "./native";
import { openStylus } from "./stylus-ui";
import { LAST_SYNC_AT, localStore, takeConflicts } from "./store-adapter";
import { AuthRequiredError, DriveClient, GoogleAuth, exportBackup, importBackup, syncNow } from "./sync";
import { activeSpace, listSpaces, spaceKey, type Space } from "./spaces";
import { ask, askText } from "./dialogs";

const CLIENT = "bobbywriter.clientId";
const K = { pass: "bobbywriter.passphrase", auto: "bobbywriter.autoSync", last: "bobbywriter.lastSync", account: "bobbywriter.account" };
const get = (k: string, id?: string) => localStorage.getItem(spaceKey(k, id));
const set = (k: string, v: string) => localStorage.setItem(spaceKey(k), v);
const auths = new Map<string, GoogleAuth>();
/** Each space signs in to Google separately. */
const authFor = (id = activeSpace().id) => {
  let a = auths.get(id);
  if (!a) { a = new GoogleAuth({ keySuffix: id === "personal" ? "" : `@${id}` }); auths.set(id, a); }
  return a;
};
let busy: Promise<string> | null = null;
let timer = 0;
let onSynced: () => void = () => {};

const clientId = () => localStorage.getItem(CLIENT)?.trim() ?? "";
const autoOn = () => get(K.auto) === "1";
/** The Google account a space last synced with, if known. */
export const accountOf = (id?: string) => get(K.account, id) ?? "";

/** What the sync pill in the sidebar shows. */
export type SyncState = "off" | "idle" | "syncing" | "ok" | "error" | "signin";
export const syncInfo = { state: "idle" as SyncState, at: 0, msg: "" };
/** Reload the pill's state for the active space (after switching spaces). */
export function resetSyncInfo() {
  syncInfo.state = clientId() ? "idle" : "off";
  syncInfo.at = Number(get(LAST_SYNC_AT) ?? 0);
  syncInfo.msg = "";
}
resetSyncInfo();
/** Resolves once no sync is running (switching spaces waits for this). */
export const whenSyncIdle = async () => { while (busy) await busy.catch(() => undefined); };
const announce = (state: SyncState, msg = "") => {
  syncInfo.state = state;
  syncInfo.msg = msg;
  dispatchEvent(new Event("bw-sync"));
};

/** Run a sync. interactive=false never shows a sign-in window. */
export function runSync(interactive: boolean): Promise<string> {
  if (busy) return Promise.resolve("A sync is already running");
  busy = doSync(interactive).finally(() => { busy = null; });
  return busy;
}

/** Ask Drive which account this is (best effort; appdata scope allows it). */
async function lookupAccount(getToken: () => Promise<string>): Promise<string> {
  try {
    const r = await fetch("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)", { headers: { Authorization: `Bearer ${await getToken()}` } });
    if (!r.ok) return "";
    return ((await r.json()) as { user?: { emailAddress?: string } }).user?.emailAddress ?? "";
  } catch { return ""; }
}

async function doSync(interactive: boolean): Promise<string> {
  const id = clientId();
  if (!id) { announce("off"); return "Add your Google OAuth client ID in Settings first"; }
  announce("syncing");
  const auth = authFor();
  try {
    auth.configure(id);
    const getToken = auth.tokenProvider();
    if (interactive) await auth.getToken(true);
    const drive = new DriveClient({ getToken });
    const r = await syncNow(localStore, { drive, passphrase: get(K.pass) || undefined });
    if (!get(K.account)) { const email = await lookupAccount(() => getToken()); if (email) set(K.account, email); }
    const copies = takeConflicts();
    const msg = `Synced: ${r.pushed} up, ${r.pulled} down, ${r.blobsUp + r.blobsDown} files${copies ? `. ${copies} page${copies > 1 ? "s were" : " was"} edited on two devices, so this device's version was kept as a conflict copy` : ""}`;
    set(K.last, `${new Date().toLocaleString()} · ${msg}`);
    syncInfo.at = Date.now();
    set(LAST_SYNC_AT, String(syncInfo.at));
    if (r.pulled || r.blobsDown || copies) onSynced();
    announce("ok", msg);
    return msg;
  } catch (e) {
    if (e instanceof AuthRequiredError) { announce("signin", "Sign in to Google to sync"); return "Sign in to Google to sync"; }
    const msg = `Sync failed: ${(e as Error).message}`;
    announce("error", msg);
    return msg;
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
const esc = (v: string) => v.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);
let soon = 0;

/** Space actions the app handles (switching reloads the library). */
const THEMES: [ThemePref, string][] = [["system", "System"], ["light", "Light"], ["dark", "Dark"], ["black", "Black"]];

export interface SpaceHooks { switchTo(id: string): Promise<void>; add(name: string): Promise<void>; rename(id: string, name: string): void; remove(id: string): Promise<void> }

export function openSettings(changed: () => void, spaces: SpaceHooks) {
  const s = sheet({ title: "Settings", sub: "Spaces, sync, backup, stylus and app info", cls: "settings" });
  const wrap = s.el;
  const spaceRow = (sp: Space) => {
    const on = sp.id === activeSpace().id;
    const acct = accountOf(sp.id);
    return `<div class="space-row${on ? " on" : ""}"><i style="background:${sp.color}"></i>
      <div class="grow"><b dir="auto">${esc(sp.name)}</b><small>${acct ? esc(acct) : "No Google account yet"}${on ? " · open now" : ""}</small></div>
      ${on ? "" : `<button data-sw="${sp.id}">Open</button>`}
      <button class="icon-btn" data-ren="${sp.id}" title="Rename">${icon("edit", 16)}</button>
      ${sp.id === "personal" ? "" : `<button class="icon-btn danger" data-del="${sp.id}" title="Delete this space">${icon("trash", 16)}</button>`}</div>`;
  };
  const draw = (status = "") => {
    const keep = s.body.scrollTop;
    const sp = activeSpace();
    const signedIn = authFor().isSignedIn();
    s.body.innerHTML = `
      <div class="sec first">
        <h4>Spaces</h4>
        <p class="hint">Each space is its own library with its own Google account, so work and personal notes never mix. Switch spaces from the top of the side panel.</p>
        <div class="space-list">${listSpaces().map(spaceRow).join("")}</div>
        <div class="seg"><button data-a="addspace">${icon("plus", 16)}<span>Add a space</span></button></div>
      </div>
      <div class="sec">
        <h4>Appearance</h4>
        <div class="themes" role="radiogroup" aria-label="Theme">${THEMES.map(([id, label]) => `
          <button role="radio" aria-checked="${themePref() === id}" class="theme-opt${themePref() === id ? " on" : ""}" data-theme-pick="${id}">
            <span class="tprev tp-${id}"><i></i><i></i><i></i></span><b>${label}</b></button>`).join("")}</div>
        <p class="hint">System follows the tablet's light or dark setting. Black uses true black, which saves battery on OLED screens.</p>
        <label class="row"><input type="checkbox" data-darkpaper ${darkPaper() ? "checked" : ""}> New ink pages use black paper while the app is dark</label>
        <h5 class="subh">Full screen</h5>
        <div class="segc" role="radiogroup" aria-label="Full screen">${([["always", "Always"], ["writing", "While writing"], ["off", "Off"]] as const).map(([id, label]) =>
          `<button role="radio" aria-checked="${fullPref() === id}" class="${fullPref() === id ? "on" : ""}" data-full-pick="${id}">${label}</button>`).join("")}</div>
        <p class="hint">Hides the tablet's status and navigation bars. Swipe in from the top or bottom edge to see them for a moment.</p>
      </div>
      <div class="sec">
        <h4>Google Drive for <span class="sp-name" style="color:${sp.color}">${esc(sp.name)}</span></h4>
        <p class="hint">${esc(sp.name)} syncs through a hidden app folder in ${accountOf() ? `<b>${esc(accountOf())}</b>` : "the Google account you sign in with here"}, so every device that opens this space with that account gets the same notes. The app can only see that folder, not the rest of the Drive.</p>
        <details class="howto" ${clientId() ? "" : "open"}><summary>One-time setup: get a client ID (about 5 minutes)</summary>
          <ol>
            <li>On a computer, open <b>console.cloud.google.com</b> and create a project (any name, e.g. NoteBob).</li>
            <li>APIs and Services, Library: turn on <b>Google Drive API</b>.</li>
            <li>OAuth consent screen: External, app name NoteBob, your email. Add the scope <code>drive.appdata</code>, and under <b>Test users</b> add <b>every</b> Google account you will sync with (for example your personal and your work account).</li>
            <li>Credentials, Create credentials, OAuth client ID:
              <ul>
                <li>${isNative() ? "<b>For this Android app:</b> type <b>iOS</b>, bundle ID <code>com.bobbywriter.app</code>." : "<b>For this web app:</b> type <b>Web application</b>, and add <code>" + location.origin + "</code> under Authorized JavaScript origins."}</li>
                <li>${isNative() ? "For the web version, make a second one of type Web application." : "For the Android app, make a second one of type iOS with bundle ID <code>com.bobbywriter.app</code>."}</li>
              </ul></li>
            <li>Copy the client ID (ends in <code>apps.googleusercontent.com</code>), paste it below, then tap Sign in and sync.</li>
          </ol>
          <p class="hint">The client ID is not a password. Paste it on each device once; every space uses it.</p>
          <p class="hint"><b>Work account on Google Workspace?</b> The Workspace admin may need to allow the app: Admin console, Security, Access and data control, API controls, Manage third-party app access, then add the client ID as trusted.</p>
        </details>
        <label>OAuth client ID (all spaces) <input data-k="client" value="${clientId()}" placeholder="1234-abc.apps.googleusercontent.com"></label>
        <label>Encryption passphrase for ${esc(sp.name)} (optional) <input data-k="pass" type="password" value="${esc(get(K.pass) ?? "")}" placeholder="Leave empty for no encryption"></label>
        <p class="hint">With a passphrase, this space's notes are encrypted on this device before upload. Use the same passphrase on every device. If you lose it, the synced copy cannot be read.</p>
        <label class="row"><input type="checkbox" data-k="auto" ${autoOn() ? "checked" : ""}> Sync ${esc(sp.name)} automatically: shortly after you stop editing, when the app opens or goes to the background, and every 5 minutes</label>
        <div class="seg"><button data-a="sync" class="primary">${signedIn ? "Sync now" : `Sign in to ${esc(sp.name)} and sync`}</button>${signedIn || accountOf() ? `<button data-a="signout">Sign out${accountOf() ? ` of ${esc(accountOf())}` : ""}</button>` : ""}</div>
        <p class="hint">${signedIn ? "" : "Google asks which account to use. Pick the one this space belongs to."}</p>
        <p class="status">${status || get(K.last) || "Not synced yet"}</p>
      </div>
      <div class="sec">
        <h4>Quick notes</h4>
        <p class="hint">The ${"\u26a1"} button next to New, Ctrl+Shift+N, or long-press the app icon for Quick note and New task. Quick notes land in the Quick Notes folder.</p>
        <div class="seg quickkind">
          <button data-quickkind="ink" class="${quickKind() === "ink" ? "on" : ""}">Handwriting page</button>
          <button data-quickkind="text" class="${quickKind() === "text" ? "on" : ""}">Text note</button>
        </div>
        ${isNative() ? `<div class="seg"><button data-pinwidget>Add the Today widget to the home screen</button></div><p class="hint" data-widgethint>Shows today's tasks with Quick note and New task. You can also long-press an empty spot on the home screen, then Widgets, then NoteBob.</p>` : ""}
      </div>
      <div class="sec">
        <h4>Tasks</h4>
        <p class="hint">Any <code>- [ ]</code> line in a text note is a task. Add dates and priorities from the Tasks view, or type them: <code>@2026-12-20T15:00</code>, <code>!1</code> to <code>!3</code>, <code>*weekly</code>.</p>
        <label class="row"><input type="checkbox" data-remind ${remindersOn() ? "checked" : ""}> Reminders for ${esc(sp.name)} tasks</label>
        <label class="row inline">Remind me about tasks without a time at <input type="time" data-allday value="${allDayAt()}"></label>
        <p class="hint">${isNative() ? "Reminders are system notifications, so they arrive with the app closed." : "In the browser, reminders only arrive while this tab is open. The Android app delivers them with the app closed."}</p>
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
        <p class="hint">A single file with every page, recording, image and PDF in ${esc(activeSpace().name)}. Import merges it into this space: newer pages on this device are kept.</p>
        <div class="seg"><button data-a="export">Export backup</button><button data-a="import">Import backup</button></div>
        <input type="file" accept="application/json,.json" hidden>
      </div>
      <div class="sec">
        <h4>About</h4>
        <p class="hint">NoteBob runs as an installable web app (PWA) and as an Android APK built by GitHub Actions. Your notes live on this device first.</p>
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
    const k = el.dataset.k;
    if (el.hasAttribute("data-remind")) { setRemindersOn(el.checked); dispatchEvent(new Event("bw-edited")); return; }
    if (el.hasAttribute("data-allday")) { if (el.value) setAllDayAt(el.value); dispatchEvent(new Event("bw-edited")); return; }
    if (el.hasAttribute("data-darkpaper")) { setDarkPaper(el.checked); return; }
    if (el.hasAttribute("data-idx")) { setIndexOn(el.checked); if (el.checked) dispatchEvent(new Event("bw-reindex")); return; }
    if (!k) return;
    if (k === "auto") { set(K.auto, el.checked ? "1" : "0"); startAutoSync(changed); }
    else if (k === "pass") set(K.pass, el.value.trim());
    else if (k === "client") { localStorage.setItem(CLIENT, el.value.trim()); announce(clientId() ? "idle" : "off"); }
  });
  wrap.addEventListener("click", async (e) => {
    const b = (e.target as HTMLElement).closest<HTMLElement>("button");
    if (b?.hasAttribute("data-pinwidget")) {
      const r = await pinWidget();
      const hint = wrap.querySelector<HTMLElement>("[data-widgethint]");
      if (hint && r && !r.requested) hint.textContent = "This launcher can't add widgets for apps. Long-press an empty spot on the home screen, tap Widgets (or Service widgets), and pick NoteBob Today.";
      return;
    }
    if (b?.dataset.quickkind) {
      setQuickKind(b.dataset.quickkind as QuickKind);
      wrap.querySelectorAll("[data-quickkind]").forEach((x) => x.classList.toggle("on", x === b));
      return;
    }
    if (b?.dataset.dl) {
      const l = b.dataset.dl as HwLang;
      (b as HTMLButtonElement).disabled = true;
      b.textContent = "Downloading (about 20 MB)…";
      try { await downloadModel(l); dispatchEvent(new Event("bw-reindex")); } catch (err) { b.textContent = `Failed: ${(err as Error).message}`; return; }
      return void models();
    }
    if (b?.dataset.fullPick) { setFullPref(b.dataset.fullPick as FullPref); return draw(); }
    if (b?.dataset.themePick) { setThemePref(b.dataset.themePick as ThemePref); return draw(); }
    if (b?.dataset.sw) { await spaces.switchTo(b.dataset.sw); return draw(); }
    if (b?.dataset.ren) {
      const sp = listSpaces().find((x) => x.id === b.dataset.ren);
      const name = sp && (await askText("Rename space", sp.name, { ok: "Rename" }));
      if (name) { spaces.rename(sp.id, name); draw(); }
      return;
    }
    if (b?.dataset.del) {
      const sp = listSpaces().find((x) => x.id === b.dataset.del);
      if (!sp || !(await ask(`Delete the ${sp.name} space?`, { message: "Its pages are removed from this device. A copy synced to Google Drive stays there and comes back if you add the space again and sign in to the same account.", ok: "Delete space", danger: true }))) return;
      await spaces.remove(sp.id);
      return draw();
    }
    const a = b?.dataset.a;
    if (a === "addspace") {
      const name = await askText("New space", "", { placeholder: "For example: Lynkrs, Studio, Uni", ok: "Create space", message: "A separate library with its own Google account." });
      if (name) { await spaces.add(name); draw(); }
    } else if (a === "sync") { draw("Syncing…"); draw(await runSync(true)); changed(); }
    else if (a === "stylus") { s.close(); openStylus(); }
    else if (a === "signout") { await authFor().signOut(); localStorage.removeItem(spaceKey(K.account)); announce(clientId() ? "signin" : "off", "Signed out"); draw("Signed out"); }
    else if (a === "export") {
      draw("Preparing backup…");
      const blob = await exportBackup(localStore);
      await saveFile(`bobbywriter-${activeSpace().name.toLowerCase().replace(/[^a-z0-9]+/g, "-")}-backup-${new Date().toISOString().slice(0, 10)}.json`, blob);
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
