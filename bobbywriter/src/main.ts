import "./styles.css";
import "./ink/ink.css";
import { deleteBlob, dropSpaceDb, getBlob, loadFolders, loadNotebooks, loadNotes, purgeNote, putBlobIn, saveFolder, saveNoteIn, saveNotebook, saveNote, storeFile, uid, useSpaceDb } from "./db";
import { activeSpace, addSpace, listSpaces, removeSpace, setActiveSpace, updateSpace, type Space } from "./spaces";
import { InkEditor, loadPrefs } from "./ink/editor";
import { blobIds, inkThumb, newInkDoc, normalizeInk } from "./ink/doc";
import { importPdf } from "./ink/pdf";
import { setSaver } from "./ink/save";
import { extractTags, renderMarkdown, titleOf } from "./markdown";
import { Recorder, fmtTime, type Recording } from "./media/audio";
import { hwLang, recognize, setHwLang, type HwLang } from "./media/ocr";
import { isNative, launchUrl, onAppUrl, onBackButton, saveFile } from "./native";
import { enableTabDrag, syncIndicator } from "./tabs";
import { pushWidget } from "./widget";
import { parseQuickLink, quickKind, quickTitle, QUICK_FOLDER, type QuickAction, type QuickKind } from "./quick";
import { icon } from "./icons";
import { askPageSetup } from "./pagesetup";
import { accountOf, openSettings, resetSyncInfo, runSync, startAutoSync, syncInfo, whenSyncIdle, type SpaceHooks } from "./settings";
import { fileName, pdfOf } from "./share/exporter";
import { openStylus } from "./stylus-ui";
import { ask, askText, busy, choose, chooseTiles, closeTop, sheet, tell, toast } from "./dialogs";
import type { Folder, Note, Notebook } from "./types";
import { completeLink, firstLine, openLinkAt, sameTitle, snippet, suggestTitles, wikiLinks } from "./smart/links";
import { Indexer } from "./smart/indexer";
import { applyTheme, darkPaper, isDark, watchSystemTheme } from "./theme";
import { clearForced, initScreen, setWriting, toggleFull, isFull } from "./screen";
import { completeTask, formatFields, parseQuick, removeTask, tasksIn, updateTask, ymd, type Quick, type Repeat, type TaskFields } from "./tasks/parse";
import { listHtml as tasksListHtml, quickChips, sheetHtml as taskSheetHtml, grouped, type ListedTask, type TaskView } from "./tasks/view";
import { onReminderTap, schedule as scheduleReminders, upcoming } from "./tasks/reminders";
import { addMinutes, clock, focusState, leftMs, startFocus, stopFocus, tickFocus, togglePause } from "./tasks/focus";

type Scope = { kind: "tasks"; view: TaskView } | { kind: "all" } | { kind: "pinned" } | { kind: "folder"; id: string | null } | { kind: "notebook"; id: string } | { kind: "trash" };

const state = {
  notes: [] as Note[],
  folders: [] as Folder[],
  notebooks: [] as Notebook[],
  scope: { kind: "folder", id: null } as Scope,
  tag: null as string | null,
  query: "",
  activeId: null as string | null,
  preview: false,
  focus: false,
  full: false,
  tapes: false,
  /** Page shown beside the active one (wide screens). */
  splitId: null as string | null,
  /** Pages picked in select mode (null when not selecting). */
  sel: null as Set<string> | null,
  /** Show only pages with this color label. */
  label: null as string | null,
};

/* ---------- organizing: sort, view, labels ---------- */
type SortBy = "edited" | "created" | "title";
type ViewMode = "cards" | "grid" | "compact";
const LABELS = [["red", "Red", "#ff3b30"], ["orange", "Orange", "#ff9500"], ["yellow", "Yellow", "#ffcc00"], ["green", "Green", "#34c759"], ["blue", "Blue", "#007aff"], ["purple", "Purple", "#af52de"], ["gray", "Gray", "#8e8e93"]] as const;
const labelColor = (l?: string) => LABELS.find((x) => x[0] === l)?.[2];
const sortBy = (): SortBy => { const v = localStorage.getItem("bobbywriter.sort"); return v === "created" || v === "title" ? v : "edited"; };
const viewMode = (): ViewMode => { const v = localStorage.getItem("bobbywriter.view"); return v === "grid" || v === "compact" ? v : "cards"; };
const sortPages = (a: Note, b: Note) => {
  const by = sortBy();
  return Number(b.pinned) - Number(a.pinned) ||
    (by === "title" ? pageTitle(a).localeCompare(pageTitle(b), undefined, { numeric: true, sensitivity: "base" }) : by === "created" ? b.createdAt - a.createdAt : b.updatedAt - a.updatedAt);
};
const byLabel = (n: Note) => !state.label || n.label === state.label;

const COVERS = [
  ["plain", "Plain"], ["leather", "Leather"], ["linen", "Linen"], ["dots", "Polka dots"], ["stripes", "Stripes"], ["grid", "Graph"],
  ["canvas", "Canvas"], ["marble", "Marble"], ["waves", "Waves"], ["carbon", "Carbon"], ["glow", "Gradient"], ["chevron", "Chevron"],
  ["terrazzo", "Terrazzo"], ["kraft", "Kraft fiber"],
] as const;
const NB_COLORS = ["#3a70b8", "#e5484d", "#2fa84f", "#f5a524", "#6e56cf", "#e93d82", "#0f9d8a", "#8b5e3c", "#1e3a66", "#3b3f46", "#6f8f5a", "#c8a27a", "#f07a5a", "#9aa7b8"];
const NB_COLOR_NAMES = ["Blue", "Red", "Green", "Amber", "Violet", "Pink", "Teal", "Brown", "Navy", "Graphite", "Sage", "Kraft", "Coral", "Steel"];
const root = document.getElementById("app")!;
const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

/** Save a page and let auto-sync know something changed. */
const persist = (n: Note) => { dispatchEvent(new Event("bw-edited")); return saveNote(n); };

/* ---------- queries ---------- */
const livePages = () => state.notes.filter((n) => n.deletedAt === null);
/** The trash: deleted pages, not the stubs left by pages moved to another space. */
const trashed = () => state.notes.filter((n) => n.deletedAt !== null && !n.movedOut);
const liveFolders = () => state.folders.filter((f) => f.deletedAt === null);
const liveNotebooks = () => state.notebooks.filter((b) => b.deletedAt === null);
const active = () => state.notes.find((n) => n.id === state.activeId) ?? null;
const folderOf = (id: string | null) => state.folders.find((f) => f.id === id);
const notebookOf = (id: string | null) => state.notebooks.find((b) => b.id === id);
const INK_NAMES = { infinite: "Freeform page", paged: "Notebook page", endless: "Endless page" } as const;
const pageTitle = (n: Note) =>
  n.title?.trim() || (n.kind === "ink" ? firstLine(n.ocrText || n.autoText) || INK_NAMES[n.ink?.layout ?? "infinite"] : titleOf(n.body) || "Empty note");
const childFolders = (p: string | null) => liveFolders().filter((f) => f.parentId === p).sort((a, b) => a.name.localeCompare(b.name));
const notebooksIn = (p: string | null) => liveNotebooks().filter((b) => b.folderId === p).sort((a, b) => (a.order ?? 1e9) - (b.order ?? 1e9) || a.name.localeCompare(b.name));
const loosePages = (p: string | null) => livePages().filter((n) => n.notebookId === null && n.folderId === p);
const pagesOf = (nb: string) => livePages().filter((n) => n.notebookId === nb).sort((a, b) => a.createdAt - b.createdAt);
const sortRecent = (a: Note, b: Note) => Number(b.pinned) - Number(a.pinned) || b.updatedAt - a.updatedAt;

function folderCount(id: string): number {
  return childFolders(id).length + notebooksIn(id).length + loosePages(id).length;
}
function path(id: string | null): string {
  const names: string[] = [];
  for (let f = folderOf(id); f; f = folderOf(f.parentId)) names.unshift(f.name);
  return ["Library", ...names].join(" / ");
}
function descendants(id: string): Set<string> {
  const out = new Set<string>([id]);
  for (const f of liveFolders()) if (f.parentId && out.has(f.parentId)) out.add(f.id);
  for (let changed = true; changed; ) {
    changed = false;
    for (const f of liveFolders()) if (f.parentId && out.has(f.parentId) && !out.has(f.id)) { out.add(f.id); changed = true; }
  }
  return out;
}
function allTags(): [string, number][] {
  const counts = new Map<string, number>();
  for (const n of livePages()) if (n.kind === "text") for (const t of extractTags(n.body)) counts.set(t, (counts.get(t) ?? 0) + 1);
  return [...counts].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
}
const searchText = (n: Note) =>
  [pageTitle(n), n.kind === "text" ? n.body : "", n.ocrText ?? "", n.autoText ?? "", ...(n.ink?.objects ?? []).map((o) => o.text ?? ""), ...(n.audio ?? []).map((a) => a.name)]
    .join(" ")
    .toLowerCase();

/* ---------- sidebar ---------- */
const sameScope = (s: Scope) => JSON.stringify(s) === JSON.stringify(state.scope);

function treeHtml(parent: string | null, depth: number): string {
  const pad = `style="padding-inline-start:${10 + depth * 14}px"`;
  let out = "";
  for (const f of childFolders(parent)) {
    const s: Scope = { kind: "folder", id: f.id };
    out += `<button class="nav${sameScope(s) && !state.tag ? " on" : ""}" ${pad} data-scope='${esc(JSON.stringify(s))}'><span${f.color ? ` class="fcol" style="--nb:${f.color}"` : ""}>${icon("folder")}${esc(f.name)}</span><em>${folderCount(f.id)}</em></button>`;
    out += treeHtml(f.id, depth + 1);
  }
  for (const b of notebooksIn(parent)) {
    const s: Scope = { kind: "notebook", id: b.id };
    out += `<button class="nav${sameScope(s) && !state.tag ? " on" : ""}" ${pad} data-scope='${esc(JSON.stringify(s))}'><span><i class="dot" style="background:${b.color}"></i>${esc(b.name)}</span><em>${pagesOf(b.id).length}</em></button>`;
  }
  return out;
}

function sidebarHtml(): string {
  const item = (label: string, s: Scope, count: number, ic: string) =>
    `<button class="nav${sameScope(s) && !state.tag ? " on" : ""}" data-scope='${esc(JSON.stringify(s))}'><span>${icon(ic)}${esc(label)}</span><em>${count}</em></button>`;
  const tags = allTags()
    .map(([t, c]) => `<button class="chip${state.tag === t ? " on" : ""}" data-tag="${esc(t)}">#${esc(t)} <em>${c}</em></button>`)
    .join("");
  return `
    <div class="brand"><img src="./logo-128.png" alt="" width="30" height="30"><span>Note<b>Bob</b></span><button class="gear icon-btn" id="settings" title="Settings, sync and backup">${icon("settings")}</button></div>
    ${spaceSwitch()}
    ${syncPill()}
    ${focusPill()}
    ${item("Library", { kind: "folder", id: null }, folderCount0(), "library")}
    ${treeHtml(null, 1)}
    ${item("All pages", { kind: "all" }, livePages().length, "grid")}
    ${item("Pinned", { kind: "pinned" }, livePages().filter((n) => n.pinned).length, "pin")}
    ${tasksNav()}
    <div class="label">Tags</div>
    <div class="chips">${tags || '<div class="empty-s">Type #tag inside a text note</div>'}</div>
    ${item("Trash", { kind: "trash" }, trashed().length, "trash")}`;
}
function ago(t: number): string {
  const m = Math.round((Date.now() - t) / 60000);
  if (m < 1) return "just now";
  if (m < 60) return `${m} min ago`;
  const h = Math.round(m / 60);
  return h < 24 ? `${h} h ago` : new Date(t).toLocaleDateString();
}
function spaceSwitch(): string {
  const cur = activeSpace();
  return `<div class="spaces" role="tablist" aria-label="Spaces">${listSpaces().map((sp) =>
    `<button class="space${sp.id === cur.id ? " on" : ""}" role="tab" aria-selected="${sp.id === cur.id}" data-space="${sp.id}" style="--sp:${sp.color}" title="${esc(accountOf(sp.id) || sp.name)}"><i></i><span dir="auto">${esc(sp.name)}</span></button>`).join("")}</div>`;
}
/* ---------- tasks ---------- */
const today = () => ymd(new Date());
function allTasks(): ListedTask[] {
  return livePages().filter((n) => n.kind === "text").flatMap((n) => tasksIn(n.id, n.body).map((t) => ({ ...t, noteTitle: pageTitle(n) })));
}
function tasksNav(): string {
  const due = grouped(allTasks(), "today", today()).reduce((k, [, l]) => k + l.length, 0);
  const on = state.scope.kind === "tasks" && !state.tag;
  return `<button class="nav${on ? " on" : ""}" data-scope='${esc(JSON.stringify({ kind: "tasks", view: "today" }))}'><span>${icon("tasks")}Tasks</span><em class="${due ? "due" : ""}">${due}</em></button>`;
}
let quick: Quick | null = null;
function tasksPanel(view: TaskView): string {
  return `
    <div class="bar">
      <button id="drawer" class="mob icon-btn" title="Menu">${icon("menu")}</button>
      <input id="search" type="search" dir="auto" placeholder="Search all pages" value="${esc(state.query)}" />
    </div>
    <div class="crumb"><strong>Tasks</strong><span>From checklists in your text notes</span></div>
    ${tasksListHtml(allTasks(), view, today(), quick)}`;
}
const findTask = (key: string) => {
  const [id, line] = key.split(":");
  const n = state.notes.find((x) => x.id === id);
  const t = n ? tasksIn(n.id, n.body).find((x) => x.line === +line) : undefined;
  return n && t ? { n, t: { ...t, noteTitle: pageTitle(n) } as ListedTask } : null;
};
const INBOX = "Inbox";
async function inboxNote(): Promise<Note> {
  const found = livePages().find((n) => n.kind === "text" && /^#\s+Inbox\s*$/m.test(n.body.split("\n")[0] ?? ""));
  if (found) return found;
  const t = now();
  const n: Note = { id: uid(), kind: "text", body: `# ${INBOX}\n`, folderId: null, notebookId: null, pinned: false, createdAt: t, updatedAt: t, deletedAt: null };
  state.notes.push(n);
  await persist(n);
  return n;
}
async function addQuickTask(text: string) {
  const q = parseQuick(text, today());
  if (!q.title && !q.found.length) return;
  const view = state.scope.kind === "tasks" ? state.scope.view : "all";
  if (!q.due && view === "today") q.due = today();      // like TickTick: adding in Today means today
  const n = await inboxNote();
  const body = n.body.replace(/\n*$/, "\n");
  await touchPage(n, { body: `${body}- [ ] ${formatFields({ ...q, title: q.title || "Untitled task" })}\n` });
  render(["side", "list"]);
  const box = document.getElementById("qadd") as HTMLInputElement | null;
  quick = box?.value.trim() ? parseQuick(box.value, today()) : null;
  const chips = document.getElementById("qchips");
  if (chips) chips.innerHTML = quick ? quickChips(quick, today()) : "";
  box?.focus();
  const fresh = document.querySelector<HTMLElement>(".trow:last-of-type");
  fresh?.classList.add("fresh");
}
async function checkTask(key: string, row?: HTMLElement | null) {
  const f = findTask(key);
  if (!f) return;
  const finishing = !f.t.done && !f.t.repeat;
  if (row && !matchMedia("(prefers-reduced-motion: reduce)").matches) {
    row.classList.add(f.t.done ? "undoing" : "completing");
    await new Promise((r) => setTimeout(r, finishing ? 380 : 220));
  }
  await touchPage(f.n, { body: completeTask(f.n.body, f.t.line, today()) });
  render(state.activeId === f.n.id ? ["side", "list", "body"] : ["side", "list"]);
  if (finishing && navigator.vibrate) navigator.vibrate(8);
}
function openTaskSheet(key: string) {
  const f = findTask(key);
  if (!f) return;
  const { n, t } = f;
  const sh = sheet({
    title: t.done ? "Completed task" : "Task", cls: "tasksheet", body: `<form>${taskSheetHtml(t, today())}</form>`,
    foot: `<button type="button" class="danger" data-a="del">${icon("trash", 16)}Delete</button><span class="grow"></span>
      <button type="button" data-a="focus">${icon("timer", 16)}Focus</button><button type="button" data-a="open">${icon("note", 16)}Open page</button><button type="button" class="primary" data-a="save">Done</button>`,
  });
  const form = sh.body.querySelector("form")!;
  const val = (name: string) => (form.elements.namedItem(name) as HTMLInputElement).value;
  let prio = t.prio;
  const syncDates = () => {
    const due = val("due");
    (form.elements.namedItem("time") as HTMLInputElement).disabled = !due;
    form.querySelectorAll<HTMLElement>("[data-due]").forEach((b) => b.classList.toggle("on", b.dataset.due === due));
    (form.querySelector("[data-notime]") as HTMLElement).hidden = !val("time");
  };
  form.addEventListener("click", (e) => {
    const b = (e.target as HTMLElement).closest<HTMLElement>("button");
    if (!b) return;
    if (b.dataset.due !== undefined) { (form.elements.namedItem("due") as HTMLInputElement).value = b.dataset.due; if (!b.dataset.due) (form.elements.namedItem("time") as HTMLInputElement).value = ""; syncDates(); }
    else if (b.dataset.prio) { prio = +b.dataset.prio as TaskFields["prio"]; form.querySelectorAll("[data-prio]").forEach((x) => x.classList.toggle("on", x === b)); }
    else if (b.hasAttribute("data-notime")) { (form.elements.namedItem("time") as HTMLInputElement).value = ""; syncDates(); }
  });
  form.addEventListener("input", syncDates);
  form.addEventListener("submit", (e) => { e.preventDefault(); void save(true); });
  const save = async (closeAfter: boolean) => {
    const cur = findTask(key);                      // the note may have changed while the sheet was open
    if (!cur || cur.t.title !== t.title) return void sh.close();
    const due = val("due") || undefined;
    const patch: Partial<TaskFields> = { title: val("title").trim() || t.title, due, time: due ? val("time") || undefined : undefined, prio, repeat: (val("repeat") || undefined) as Repeat | undefined };
    const body = updateTask(cur.n.body, cur.t.line, patch);
    if (body !== cur.n.body) { await touchPage(cur.n, { body }); render(state.activeId === n.id ? ["side", "list", "body"] : ["side", "list"]); }
    if (closeAfter) sh.close();
  };
  sh.foot.addEventListener("click", async (e) => {
    const a = (e.target as HTMLElement).closest<HTMLElement>("[data-a]")?.dataset.a;
    if (a === "save") await save(true);
    else if (a === "open") { await save(true); state.activeId = n.id; state.preview = true; render(["list", "bar", "body"]); }
    else if (a === "focus") { await save(true); startFocus(val("title") || t.title, n.id); render(["side"]); openFocusSheet(); }
    else if (a === "del") {
      const cur = findTask(key);
      if (!cur || !(await ask("Delete this task?", { message: `"${cur.t.title}" is removed from ${cur.t.noteTitle}.`, ok: "Delete", danger: true }))) return;
      await touchPage(cur.n, { body: removeTask(cur.n.body, cur.t.line) });
      sh.close();
      render(state.activeId === n.id ? ["side", "list", "body"] : ["side", "list"]);
    }
  });
}

/* ---------- full screen: just the page ---------- */
function setFull(on: boolean) {
  if (!state.activeId) on = false;
  state.full = on;
  // Full screen also hides Android's bars, whatever the general setting says.
  if (on !== isFull()) toggleFull();
  if (!on) clearForced();
  render(["bar"]);
  window.dispatchEvent(new Event("resize"));
}
function syncFullPill() {
  let pill = document.getElementById("fullpill");
  if (state.full && state.activeId) {
    if (!pill) {
      pill = document.createElement("button");
      pill.id = "fullpill";
      pill.className = "fullpill";
      (pill as HTMLButtonElement).type = "button";
      pill.title = "Leave full screen";
      pill.innerHTML = `${icon("shrink", 16)}<span>Done</span>`;
      pill.addEventListener("click", () => setFull(false));
      document.body.append(pill);
    }
  } else pill?.remove();
}

/* ---------- focus timer ---------- */
function focusPill(): string {
  const f = focusState();
  if (!f) return "";
  return `<button class="focuspill ${f.phase}${f.paused !== undefined ? " paused" : ""}" id="focuspill" title="Focus timer">${icon("timer", 15)}<b data-fclock>${clock(leftMs(f))}</b><span dir="auto">${f.phase === "break" ? "Break" : esc(f.label)}</span></button>`;
}
function openFocusSheet() {
  const f0 = focusState();
  if (!f0) return;
  const sh = sheet({ title: "Focus", cls: "small focussheet", body: `<div class="fring"><svg viewBox="0 0 120 120"><circle cx="60" cy="60" r="54" class="track"/><circle cx="60" cy="60" r="54" class="prog" pathLength="100"/></svg><div class="fmid"><b data-fclock></b><span data-flabel dir="auto"></span></div></div>`,
    foot: `<button type="button" data-f="stop" class="danger">Stop</button><span class="grow"></span><button type="button" data-f="plus">+5 min</button><button type="button" class="primary" data-f="pause"></button>` });
  const paint = () => {
    const f = focusState();
    if (!f) return void sh.close();
    const left = leftMs(f);
    sh.el.querySelector<HTMLElement>("[data-fclock]")!.textContent = clock(left);
    sh.el.querySelector<HTMLElement>("[data-flabel]")!.textContent = f.phase === "break" ? "Break" : f.label;
    sh.el.querySelector<SVGCircleElement>(".prog")!.style.strokeDashoffset = String(100 - (left / f.len) * 100);
    sh.el.classList.toggle("brk", f.phase === "break");
    sh.foot.querySelector<HTMLElement>("[data-f=pause]")!.textContent = f.paused !== undefined ? "Resume" : "Pause";
  };
  paint();
  const iv = setInterval(paint, 500);
  sh.onClose(() => clearInterval(iv));
  sh.foot.addEventListener("click", (e) => {
    const a = (e.target as HTMLElement).closest<HTMLElement>("[data-f]")?.dataset.f;
    if (a === "stop") { stopFocus(); sh.close(); }
    else if (a === "plus") addMinutes(5);
    else if (a === "pause") togglePause();
    paint();
    render(["side"]);
  });
}
setInterval(() => {
  const ended = tickFocus();
  if (ended) {
    render(["side"]);
    void tell(ended === "focus-done" ? "Nice work. Take 5." : "Break over", ended === "focus-done" ? "A 5 minute break has started." : "Pick the next task when you're ready.");
    if (navigator.vibrate) navigator.vibrate([12, 80, 12]);
    return;
  }
  const f = focusState();
  const el = document.querySelector<HTMLElement>("#focuspill [data-fclock]");
  if (f && el) el.textContent = clock(leftMs(f));
}, 1000);
addEventListener("bw-focus", () => render(["side"]));

/* ---------- reminders ---------- */
let remindTimer: number | undefined;
function refreshReminders() {
  clearTimeout(remindTimer);
  remindTimer = window.setTimeout(async () => {
    const here = activeSpace().id;
    const lists = await Promise.all(listSpaces().map(async (sp) => {
      const notes = sp.id === here ? state.notes : await loadNotes(sp.id).catch(() => [] as Note[]);
      return notes.filter((n) => n.deletedAt === null && n.kind === "text")
        .flatMap((n) => tasksIn(n.id, n.body).map((t) => ({ ...t, noteTitle: pageTitle(n), space: sp.id })));
    }));
    await scheduleReminders(upcoming(lists.flat()));
    await pushWidget(lists.flat());
  }, 1500);
}
addEventListener("bw-edited", refreshReminders);
void onReminderTap(async (noteId, space) => {
  if (space && space !== activeSpace().id) await switchSpace(space);
  if (!state.notes.some((n) => n.id === noteId)) return;
  state.activeId = noteId;
  state.preview = true;
  render(["list", "bar", "body"]);
});

function syncPill(): string {
  const st = syncInfo.state;
  const text = { off: "Drive sync off", idle: syncInfo.at ? `Synced ${ago(syncInfo.at)}` : "Not synced yet", syncing: "Syncing…", ok: `Synced ${ago(syncInfo.at)}`, error: "Sync problem", signin: "Sign in to sync" }[st];
  return `<button class="syncpill s-${st}" id="syncpill" title="${esc(syncInfo.msg || text)}">${st === "syncing" ? '<span class="spin"></span>' : `<i></i>`}${icon("cloud", 15)}<span>${esc(text)}</span></button>`;
}
const folderCount0 = () => childFolders(null).length + notebooksIn(null).length + loosePages(null).length;

/* ---------- list ---------- */
function scopeTitle(): string {
  const s = state.scope;
  if (state.query.trim()) return "Search";
  if (state.tag) return `#${state.tag}`;
  if (s.kind === "tasks") return "Tasks";
  if (s.kind === "all") return "All pages";
  if (s.kind === "pinned") return "Pinned";
  if (s.kind === "trash") return "Trash";
  if (s.kind === "notebook") return notebookOf(s.id)?.name ?? "Notebook";
  return s.id ? folderOf(s.id)?.name ?? "Folder" : "Library";
}
function parentScope(): Scope | null {
  const s = state.scope;
  if (s.kind === "folder") return s.id ? { kind: "folder", id: folderOf(s.id)?.parentId ?? null } : null;
  if (s.kind === "notebook") return { kind: "folder", id: notebookOf(s.id)?.folderId ?? null };
  return s.kind === "all" || s.kind === "pinned" || s.kind === "trash" || s.kind === "tasks" ? { kind: "folder", id: null } : null;
}

function pageCard(n: Note, showWhere: boolean): string {
  const where = showWhere ? (n.notebookId ? notebookOf(n.notebookId)?.name ?? "" : path(n.folderId)) : "";
  const visual =
    n.kind === "ink"
      ? `<img class="thumb" alt="" src="${inkThumb(n.id + ":" + n.updatedAt, normalizeInk(n.ink))}">`
      : `<span class="prev" dir="auto">${esc(n.body.split("\n").slice(1).join(" ").replace(/\s+/g, " ").trim().slice(0, 110))}</span>`;
  const lc = labelColor(n.label);
  const picked = state.sel?.has(n.id);
  return `<div class="card page${n.id === state.activeId && !state.sel ? " on" : ""}${picked ? " picked" : ""}" data-open="${n.id}" role="button" tabindex="0"${state.sel ? ` aria-pressed="${!!picked}"` : ""}>
      ${state.sel ? `<i class="pick" aria-hidden="true">${picked ? icon("check", 14) : ""}</i>` : ""}
      <div class="ctext"><strong dir="auto">${lc ? `<i class="ldot" style="background:${lc}" title="${LABELS.find((x) => x[0] === n.label)![1]} label"></i>` : ""}${esc(pageTitle(n))}<span class="badges">${n.pinned ? icon("pin", 14) : ""}${n.audio?.length ? icon("mic", 14) : ""}</span></strong>${visual}${matchHtml(n)}
      <small>${where ? esc(where) + " · " : ""}${new Date(n.updatedAt).toLocaleDateString()}</small></div>
      <button class="dots" data-menu="page:${n.id}" title="More">${icon("more")}</button></div>`;
}
/** While searching, show where the words were found. */
function matchHtml(n: Note): string {
  const q = state.query.trim();
  if (!q || pageTitle(n).toLowerCase().includes(q.toLowerCase())) return "";
  const places: [string, string | undefined][] = [
    ["", n.kind === "text" ? n.body : undefined],
    ["In handwriting", n.ocrText],
    ["In handwriting", n.autoText],
    ["On the page", (n.ink?.objects ?? []).map((o) => o.text ?? "").join(" ")],
    ["Recording", (n.audio ?? []).map((a) => a.name).join(" ")],
  ];
  const shown = n.kind === "text" ? n.body.split("\n").slice(1).join(" ").replace(/\s+/g, " ").trim().slice(0, 110).toLowerCase() : "";
  for (const [where, text] of places) {
    if (!where && shown.includes(q.toLowerCase())) continue;
    const m = text ? snippet(text, q) : null;
    if (m) return `<span class="snip" dir="auto">${where ? `<b>${where}</b> ` : ""}${esc(m.before)}<mark>${esc(m.match)}</mark>${esc(m.after)}</span>`;
  }
  return "";
}

/* ---------- links ---------- */
const findByTitle = (t: string) => livePages().find((p) => sameTitle(pageTitle(p), t));
function backlinks(n: Note): Note[] {
  const me = pageTitle(n);
  return livePages().filter((p) => p.id !== n.id && p.kind === "text" && wikiLinks(p.body).some((t) => sameTitle(t, me))).sort(sortRecent);
}
function linksHtml(): string {
  const n = active();
  if (!n || n.deletedAt !== null) return "";
  const from = backlinks(n);
  const to = n.kind === "text" ? wikiLinks(n.body) : [];
  if (!from.length && !to.length) return "";
  const chip = (label: string, attr: string, missing = false) => `<button class="lchip${missing ? " missing" : ""}" ${attr} dir="auto">${esc(label)}</button>`;
  return `${from.length ? `<div class="lrow"><span>${icon("enter", 15)} Linked from</span>${from.map((p) => chip(pageTitle(p), `data-open="${p.id}"`)).join("")}</div>` : ""}
    ${to.length ? `<div class="lrow"><span>${icon("forward", 15)} Links to</span>${to.map((t) => { const p = findByTitle(t); return p ? chip(t, `data-open="${p.id}"`) : chip(t, `data-wl="${esc(t)}"`, true); }).join("")}</div>` : ""}`;
}

/** Open the page a [[link]] names, or offer to create it. */
async function followLink(title: string) {
  const p = findByTitle(title);
  if (p) { state.activeId = p.id; state.preview = p.kind === "text"; render(["list", "bar", "body"]); return; }
  if (!(await ask(`Create "${title}"?`, { message: "No page has that title yet. A new text note will start with it.", ok: "Create note" }))) return;
  const n = await newPage("text");
  await touchPage(n, { body: `# ${title}\n\n` });
  render();
  const ta = document.getElementById("body") as HTMLTextAreaElement | null;
  if (ta) { ta.value = n.body; ta.focus(); ta.setSelectionRange(ta.value.length, ta.value.length); }
}

/* ---------- [[ autocomplete ---------- */
function suggestBox(): HTMLElement {
  let el = document.getElementById("suggest");
  if (!el) {
    el = document.createElement("div");
    el.id = "suggest";
    el.hidden = true;
    document.getElementById("editor")!.appendChild(el);
    // Keep the caret in the note while tapping a suggestion.
    el.addEventListener("pointerdown", (e) => e.preventDefault());
    el.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest<HTMLElement>("[data-pick]");
      if (b) pickSuggestion(b.dataset.pick!);
    });
  }
  return el;
}
function updateSuggest() {
  const ta = document.getElementById("body") as HTMLTextAreaElement | null;
  const box = suggestBox();
  const open = ta && document.activeElement === ta ? openLinkAt(ta.value, ta.selectionStart) : null;
  if (!open) { box.hidden = true; return; }
  const me = active();
  const titles = suggestTitles(livePages().filter((p) => p.id !== me?.id).map(pageTitle), open.query);
  const q = open.query.trim();
  const create = q && !titles.some((t) => sameTitle(t, q)) ? `<button data-pick="${esc(q)}" class="new">${icon("plus", 15)}<span>Link to new page “${esc(q)}”</span></button>` : "";
  box.innerHTML = `<span class="lbl">Link to a page</span>${titles.map((t) => `<button data-pick="${esc(t)}">${icon("note", 15)}<span dir="auto">${esc(t)}</span></button>`).join("")}${create}`;
  box.hidden = !titles.length && !create;
}
function pickSuggestion(title: string) {
  const ta = document.getElementById("body") as HTMLTextAreaElement | null;
  const n = active();
  if (!ta || !n) return;
  const open = openLinkAt(ta.value, ta.selectionStart);
  if (!open) return;
  const r = completeLink(ta.value, open.start, ta.selectionStart, title);
  ta.value = r.text;
  ta.setSelectionRange(r.caret, r.caret);
  ta.dispatchEvent(new Event("input", { bubbles: true }));
  suggestBox().hidden = true;
}

const plural = (n: number, w: string) => `${n} ${w}${n === 1 ? "" : "s"}`;
const folderCard = (f: Folder) =>
  f.color
    ? `<div class="card folder covered cover-${f.cover ?? "plain"}" style="--nb:${f.color}" data-go='${esc(JSON.stringify({ kind: "folder", id: f.id }))}' role="button" tabindex="0"><div class="fcover" aria-hidden="true"><span class="cover"></span></div><div class="ctext"><strong>${esc(f.name)}</strong><small>${plural(folderCount(f.id), "item")}</small></div><button class="dots" data-menu="folder:${f.id}">⋯</button></div>`
    : `<div class="card folder" data-go='${esc(JSON.stringify({ kind: "folder", id: f.id }))}' role="button" tabindex="0"><div class="ctext"><strong>${icon("folder")}${esc(f.name)}</strong><small>${plural(folderCount(f.id), "item")}</small></div><button class="dots" data-menu="folder:${f.id}">⋯</button></div>`;
const notebookCard = (b: Notebook) =>
  `<div class="card notebook cover-${b.cover ?? "plain"}" style="--nb:${b.color}" data-go='${esc(JSON.stringify({ kind: "notebook", id: b.id }))}' role="button" tabindex="0"><div class="cover"></div><div class="ctext"><strong>${esc(b.name)}</strong><small>${pagesOf(b.id).length} pages</small></div><button class="dots" data-menu="notebook:${b.id}">⋯</button></div>`;

function tabIndex(strip: HTMLElement | null): { key: string; i: number } | null {
  if (!strip) return null;
  const tabs = [...strip.querySelectorAll(".nbtab:not(.add)")];
  const i = tabs.findIndex((t) => t.classList.contains("on"));
  return i < 0 ? null : { key: strip.dataset.key ?? "", i };
}
/** Swipe the page list sideways to move between notebook tabs. */
function enableTabSwipe() {
  let s: { id: number; x: number; y: number; t: number } | null = null;
  root.addEventListener("pointerdown", (e) => {
    if (e.pointerType !== "touch" || !(e.target as HTMLElement).closest("#list .cards") || !document.querySelector("#list .nbtabs")) return;
    s = { id: e.pointerId, x: e.clientX, y: e.clientY, t: performance.now() };
  });
  root.addEventListener("pointerup", (e) => {
    if (!s || e.pointerId !== s.id) return;
    const dx = e.clientX - s.x, dy = e.clientY - s.y, dt = performance.now() - s.t;
    s = null;
    if (Math.abs(dx) < 70 || Math.abs(dx) < Math.abs(dy) * 2 || dt > 600) return;
    const tabs = [...document.querySelectorAll<HTMLElement>("#list .nbtab:not(.add)")];
    const i = tabs.findIndex((t) => t.classList.contains("on"));
    const next = tabs[i + (dx < 0 ? 1 : -1)];
    if (next?.dataset.go) go(JSON.parse(next.dataset.go));
  });
  root.addEventListener("pointercancel", () => { s = null; });
}

/** A folder's notebooks as binder tabs, shown over the folder and over each of its notebooks. */
function tabsHtml(folderId: string | null, activeNb: string | null): string {
  const nbs = notebooksIn(folderId);
  if (!nbs.length) return "";
  const f = folderId ? folderOf(folderId) : null;
  const over = `<button class="nbtab over${activeNb ? "" : " on"}" role="tab" aria-selected="${!activeNb}" data-go='${esc(JSON.stringify({ kind: "folder", id: folderId }))}' style="--nb:${f?.color ?? "var(--accent)"}">${icon("folder", 15)}<span>${esc(f?.name ?? "Library")}</span></button>`;
  const tabs = nbs.map((b) => `<button class="nbtab${b.id === activeNb ? " on" : ""}" role="tab" aria-selected="${b.id === activeNb}" data-tab="${b.id}" data-go='${esc(JSON.stringify({ kind: "notebook", id: b.id }))}' style="--nb:${b.color}"><i class="dot"></i><span>${esc(b.name)}</span><em>${pagesOf(b.id).length}</em></button>`).join("");
  return `<div class="nbtabs" role="tablist" aria-label="Notebooks" data-key="${folderId ?? "root"}"><span class="ind" aria-hidden="true"></span>${over}${tabs}<button class="nbtab add" id="addtab" data-folder="${folderId ?? ""}" title="New notebook in this folder" aria-label="New notebook">${icon("plus", 15)}</button></div>`;
}

function listHtml(): string {
  const q = state.query.trim().toLowerCase();
  const s = state.scope;
  if (s.kind === "tasks" && !q && !state.tag) return tasksPanel(s.view);
  let cards = "";
  let flat: Note[] | null = null;
  if (q || state.tag) {
    flat = livePages().filter((n) => (!q || searchText(n).includes(q)) && (!state.tag || (n.kind === "text" && extractTags(n.body).includes(state.tag))) && byLabel(n)).sort(sortPages);
  } else if (s.kind === "all") flat = livePages().filter(byLabel).sort(sortPages);
  else if (s.kind === "pinned") flat = livePages().filter((n) => n.pinned && byLabel(n)).sort(sortPages);
  else if (s.kind === "trash") flat = trashed().sort((a, b) => (b.deletedAt ?? 0) - (a.deletedAt ?? 0));
  if (flat) cards = flat.map((n) => pageCard(n, true)).join("");
  else if (s.kind === "notebook") cards = pagesOf(s.id).filter(byLabel).map((n) => pageCard(n, false)).join("");
  else if (s.kind === "folder") {
    cards = (state.label ? "" : childFolders(s.id).map(folderCard).join("") + notebooksIn(s.id).map(notebookCard).join("")) + loosePages(s.id).filter(byLabel).sort(sortPages).map((n) => pageCard(n, false)).join("");
  }
  const organize = s.kind !== "trash";
  const used = new Set(livePages().map((n) => n.label).filter(Boolean));
  const chips = organize && (used.size || state.label) ? `<div class="lchips" role="radiogroup" aria-label="Filter by label">
      <button role="radio" aria-checked="${!state.label}" class="lchip${state.label ? "" : " on"}" data-label-filter="">All</button>
      ${LABELS.filter(([id]) => used.has(id) || state.label === id).map(([id, name, c]) => `<button role="radio" aria-checked="${state.label === id}" class="lchip${state.label === id ? " on" : ""}" data-label-filter="${id}" style="--lc:${c}"><i></i>${name}</button>`).join("")}</div>` : "";
  const tools = organize ? `<span class="crumb-acts">
      <button class="icon-btn${state.sel ? " on" : ""}" id="selmode" title="${state.sel ? "Stop selecting" : "Select pages"}">${icon("select", 18)}</button>
      <button class="icon-btn" id="viewopts" title="Sort and view">${icon("sort", 18)}</button></span>` : "";
  const sel = state.sel;
  const selbar = sel ? `<div class="selbar" role="toolbar" aria-label="Selected pages">
      <div class="selhead"><b>${sel.size ? `${sel.size} selected` : "Tap pages to select"}</b><button data-sel="all" class="link">Select all</button><button data-sel="done" class="primary">Done</button></div>
      <div class="selacts">
      <button data-sel="move" ${sel.size ? "" : "disabled"}>${icon("moveTo", 20)}<span>Move</span></button>
      <button data-sel="pin" ${sel.size ? "" : "disabled"}>${icon("pin", 20)}<span>Pin</span></button>
      <button data-sel="label" ${sel.size ? "" : "disabled"}>${icon("label", 20)}<span>Label</span></button>
      <button data-sel="trash" class="danger" ${sel.size ? "" : "disabled"}>${icon("trash", 20)}<span>Trash</span></button></div></div>` : "";
  const up = parentScope();
  const sub = s.kind === "folder" ? path(s.id) : s.kind === "notebook" ? `Notebook in ${path(notebookOf(s.id)?.folderId ?? null)}` : "";
  return `
    <div class="bar">
      <button id="drawer" class="mob icon-btn" title="Menu">${icon("menu")}</button>
      ${up && !flat ? `<button id="up" class="icon-btn" title="Up one level" data-go='${esc(JSON.stringify(up))}'>${icon("back")}</button>` : ""}
      <input id="search" type="search" dir="auto" placeholder="Search all pages" value="${esc(state.query)}" />
      ${s.kind === "trash" ? '<button class="danger" id="empty-trash">Empty</button>' : `<button class="icon-btn quickbtn" id="quicknote" title="Quick note (Ctrl+Shift+N)" aria-label="Quick note">${icon("quick", 18)}</button><button class="primary" id="new" title="New (Ctrl+N)">${icon("plus", 16)}<span>New</span></button>`}
    </div>
    <div class="crumb"><div><strong>${esc(scopeTitle())}</strong>${sub ? `<span>${esc(sub)}</span>` : ""}</div>${tools}</div>
    ${chips}
    ${flat ? "" : s.kind === "folder" ? tabsHtml(s.id, null) : s.kind === "notebook" ? tabsHtml(notebookOf(s.id)?.folderId ?? null, s.id) : ""}
    <div class="cards v-${viewMode()}${sel ? " selecting" : ""}">${cards || (state.label ? '<div class="empty">No pages with this label here.</div>' : '<div class="empty">Nothing here yet.<br>Tap + New to start.</div>')}</div>
    ${selbar}`;
}

/* ---------- editor ---------- */
let ink: InkEditor | null = null;
let inkFor: string | null = null;

function editorBarHtml(): string {
  const n = active();
  if (!n) return "";
  const trashed = n.deletedAt !== null;
  const common = `<button class="back icon-btn" id="back" title="Back">${icon("back")}</button>`;
  if (trashed) return `${common}<strong class="grow ttl" dir="auto">${esc(pageTitle(n))}</strong><button id="restore">Restore</button><button class="danger" id="purge">Delete forever</button>`;
  const title = n.kind === "ink" ? `<input id="title" class="ttl grow" dir="auto" placeholder="Page title" value="${esc(n.title ?? "")}">` : '<span class="grow"></span>';
  return `${common}${title}
    <button id="rec" class="${rec.recording ? "rec-on" : ""}" title="${rec.recording ? "Stop recording" : "Record audio"}">${rec.recording ? `${icon("stop", 16)}<span>${fmtTime(rec.elapsed)}</span>` : icon("mic")}</button>
    ${n.audio?.length ? `<button id="tapes" class="${state.tapes ? "on" : ""}" title="Recordings">${icon("headphones")}<span>${n.audio.length}</span></button>` : ""}
    <button id="split" class="icon-btn wide-only ${state.splitId ? "on" : ""}" title="${state.splitId ? "Close split view" : "Split view: open a second page beside this one"}">${icon("split")}</button>
    <button id="focus" class="icon-btn wide-only ${state.focus ? "on" : ""}" title="Focus: hide the side panels">${icon("sidebar")}</button>
    <button id="fullbtn" class="icon-btn" title="Full screen: just the page">${icon("expand")}</button>
    <button id="share" class="icon-btn" title="Share as PDF">${icon("share")}</button>
    <button id="move" class="icon-btn" title="Move to a notebook or folder">${icon("folder")}</button>
    <button id="pin" class="icon-btn ${n.pinned ? "on" : ""}" title="${n.pinned ? "Unpin" : "Pin"}">${icon("pin")}</button>
    ${n.kind === "text" ? `<button id="mode">${state.preview ? "Edit" : "Preview"}</button>` : ""}
    <button class="danger icon-btn" id="trash" title="Move to trash">${icon("trash")}</button>`;
}

function audioHtml(): string {
  const n = active();
  if (!n || !state.tapes || !n.audio?.length) return "";
  return n.audio
    .map((a) => `<div class="tape" data-tape="${a.id}">
      <button data-play="${a.id}" title="Play">${icon(playing?.id === a.id && !player.paused ? "pause" : "play", 16)}</button>
      <span class="tname" dir="auto">${esc(a.name)}</span>
      <span class="ttime" data-time="${a.id}">${playing?.id === a.id ? fmtTime(player.currentTime * 1000) + " / " : ""}${fmtTime(a.duration)}</span>
      <input type="range" min="0" max="${a.duration}" value="${playing?.id === a.id ? Math.round(player.currentTime * 1000) : 0}" data-seek="${a.id}" aria-label="Position">
      <button data-tmenu="${a.id}" title="More">${icon("more")}</button></div>`)
    .join("") + (n.kind === "ink" ? '<p class="hint">Playing a recording replays the writing you did while it was recording.</p>' : "");
}

/* ---------- split view ---------- */
let ink2: InkEditor | null = null;
let ink2For: string | null = null;
const splitPage = () => {
  const p = state.splitId ? state.notes.find((x) => x.id === state.splitId) : undefined;
  return p && p.deletedAt === null && p.id !== state.activeId ? p : null;
};
const spans = (n: Note): [number, number][] => (n.audio ?? []).map((a) => [a.startedAt, a.startedAt + a.duration]);

function mountSplit(force = false) {
  const host = document.getElementById("ed-split")!;
  const p = state.activeId ? splitPage() : null;
  if (!p) {
    ink2?.destroy(); ink2 = null; ink2For = null;
    host.hidden = true;
    host.innerHTML = "";
    return;
  }
  host.hidden = false;
  if (ink2For === p.id && !force && host.firstElementChild) {
    const t = host.querySelector(".sp-title");
    if (t) t.textContent = pageTitle(p);
    return;
  }
  ink2?.destroy(); ink2 = null;
  ink2For = p.id;
  host.innerHTML = `<div class="sp-bar"><strong class="sp-title" dir="auto">${esc(pageTitle(p))}</strong>
    <button class="icon-btn" data-sp="swap" title="Swap sides">${icon("swap")}</button>
    <button class="icon-btn" data-sp="open" title="Open this page on its own">${icon("expand")}</button>
    <button class="icon-btn" data-sp="close" title="Close this side">${icon("close")}</button></div><div class="sp-body"></div>`;
  const body = host.querySelector<HTMLElement>(".sp-body")!;
  if (p.kind === "ink") {
    ink2 = new InkEditor(body, normalizeInk(p.ink), (doc) => {
      p.ink = doc;
      p.updatedAt = Date.now();
      void persist(p);
      indexer.schedule(p.id);
      render(["list"]);
    });
    ink2.audioSpans = spans(p);
    // The main page stays the one keys and pencil gestures go to until the other is touched.
    if (ink) InkEditor.focused = ink;
  } else {
    body.innerHTML = `<textarea id="body2" dir="auto" spellcheck="true" placeholder="Empty note"></textarea>`;
    (body.firstElementChild as HTMLTextAreaElement).value = p.body;
  }
}

async function openSplit() {
  const n = active();
  if (!n) return;
  const pick = await choose("Open beside this page", livePages()
    .filter((p) => p.id !== n.id)
    .sort(sortRecent)
    .slice(0, 40)
    .map((p) => ({ label: pageTitle(p), value: p.id, icon: p.kind === "ink" ? "freeform" : "note", hint: p.notebookId ? notebookOf(p.notebookId)?.name : undefined })));
  if (!pick) return;
  state.splitId = pick;
  render(["bar", "body"]);
  render(["side"]);
  window.dispatchEvent(new Event("resize"));
}

function mountEditorBody(force = false) {
  const host = document.getElementById("ed-body")!;
  const n = active();
  if (!n) {
    ink?.destroy(); ink = null; inkFor = null;
    host.innerHTML = '<div class="empty big">Pick a page or start a new one</div>';
    return;
  }
  if (n.kind === "ink" && n.deletedAt === null) {
    if (ink && inkFor === n.id && !force) return;
    ink?.destroy();
    inkFor = n.id;
    host.innerHTML = "";
    ink = new InkEditor(host, normalizeInk(n.ink), (doc) => {
      n.ink = doc;
      n.updatedAt = Date.now();
      void persist(n);
      indexer.schedule(n.id);
      render(["list"]);
    });
    ink.audioSpans = spans(n);
    ink.fileTitle = pageTitle(n);
    return;
  }
  ink?.destroy(); ink = null; inkFor = null;
  if (n.kind === "ink") {
    host.innerHTML = `<div class="trashed"><img alt="" src="${inkThumb(n.id + ":" + n.updatedAt, normalizeInk(n.ink))}"></div>`;
  } else if (state.preview || n.deletedAt !== null) {
    host.innerHTML = `<article class="md" id="md">${renderMarkdown(n.body)}</article>`;
  } else {
    host.innerHTML = `<textarea id="body" dir="auto" spellcheck="true" placeholder="Start writing. Use # for headings, - [ ] for checklists, #tag for tags."></textarea>`;
    (document.getElementById("body") as HTMLTextAreaElement).value = n.body;
  }
}

type Part = "side" | "list" | "bar" | "body";
function render(parts: Part[] = ["side", "list", "bar", "body"]) {
  if (!root.firstElementChild) {
    root.innerHTML = '<div class="shell"><aside id="side"></aside><section id="list"></section><main id="editor"><div class="bar" id="ed-bar"></div><div id="ed-audio"></div><div class="ed-row"><div id="ed-body"></div><div id="ed-split" hidden></div></div><div id="ed-links"></div></main></div>';
  }
  const shell = root.firstElementChild as HTMLElement;
  shell.classList.toggle("has-note", !!state.activeId);
  shell.classList.toggle("focus", (state.focus || state.full || !!splitPage()) && !!state.activeId);
  shell.classList.toggle("full", state.full && !!state.activeId);
  setWriting(!!state.activeId);
  if (!state.activeId && state.full) { state.full = false; clearForced(); }
  syncFullPill();
  shell.classList.toggle("split", !!splitPage() && !!state.activeId);
  const has = (p: Part) => parts.includes(p);
  if (has("side")) document.getElementById("side")!.innerHTML = sidebarHtml();
  if (has("list")) {
    const searching = document.activeElement?.id === "search";
    // Keep the quick-add box exactly as it is (text, caret, focus) across re-renders.
    const qa = document.getElementById("qadd") as HTMLInputElement | null;
    const qaKeep = qa ? { v: qa.value, a: qa.selectionStart, b: qa.selectionEnd, f: document.activeElement === qa } : null;
    const prevTab = tabIndex(document.querySelector<HTMLElement>("#list .nbtabs"));
    document.getElementById("list")!.innerHTML = listHtml();
    const strip = document.querySelector<HTMLElement>("#list .nbtabs");
    syncIndicator(strip);
    // Spatial consistency: the next tab's pages arrive from the side that tab sits on.
    const nextTab = tabIndex(strip);
    if (prevTab && nextTab && prevTab.key === nextTab.key && prevTab.i !== nextTab.i) {
      document.querySelector("#list .cards")?.classList.add(nextTab.i > prevTab.i ? "from-r" : "from-l");
    }
    if (searching) {
      const s = document.getElementById("search") as HTMLInputElement;
      s.focus();
      s.setSelectionRange(s.value.length, s.value.length);
    }
    const qa2 = document.getElementById("qadd") as HTMLInputElement | null;
    if (qa2 && qaKeep) {
      qa2.value = qaKeep.v;
      if (qaKeep.f) { qa2.focus(); qa2.setSelectionRange(qaKeep.a, qaKeep.b); }
    }
  }
  if (has("bar")) {
    const bar = document.getElementById("ed-bar")!;
    bar.hidden = !state.activeId;
    if (document.activeElement?.id !== "title") bar.innerHTML = editorBarHtml();
    const strip = document.getElementById("ed-audio")!;
    strip.innerHTML = audioHtml();
    strip.hidden = !strip.innerHTML;
    const links = document.getElementById("ed-links")!;
    links.innerHTML = linksHtml();
    links.hidden = !links.innerHTML.trim();
  }
  if (has("body")) { mountEditorBody(); mountSplit(); }
}

/* ---------- dialogs ---------- */
type MenuItem = [string, () => void | Promise<void>, boolean?, string?];
function popMenu(x: number, y: number, items: MenuItem[]) {
  document.querySelector(".ctx")?.remove();
  const m = document.createElement("div");
  m.className = "ctx";
  items.forEach(([label, fn, danger, ic]) => {
    const b = document.createElement("button");
    b.innerHTML = (ic ? icon(ic) : "") + `<span>${esc(label)}</span>`;
    if (danger) b.className = "danger";
    b.onclick = async () => { m.remove(); await fn(); };
    m.appendChild(b);
  });
  document.body.appendChild(m);
  m.style.left = `${Math.min(x, innerWidth - m.offsetWidth - 8)}px`;
  m.style.top = `${Math.min(y, innerHeight - m.offsetHeight - 8)}px`;
  const off = (e: Event) => { if (!m.contains(e.target as Node)) { m.remove(); removeEventListener("pointerdown", off, true); } };
  setTimeout(() => addEventListener("pointerdown", off, true), 0);
}

type Dest = { folderId: string | null; notebookId: string | null };
async function pickDestination(opts: { notebooks: boolean; exclude?: Set<string> }): Promise<Dest | undefined> {
  const list: { label: string; value: Dest; indent: number }[] = [{ label: "Library (top level)", value: { folderId: null, notebookId: null }, indent: 0 }];
  const walk = (parent: string | null, depth: number) => {
    if (opts.notebooks) for (const b of notebooksIn(parent)) list.push({ label: `Notebook: ${b.name}`, value: { folderId: null, notebookId: b.id }, indent: depth });
    for (const f of childFolders(parent)) {
      if (opts.exclude?.has(f.id)) continue;
      list.push({ label: f.name, value: { folderId: f.id, notebookId: null }, indent: depth });
      walk(f.id, depth + 1);
    }
  };
  walk(null, 1);
  return choose("Move to", list.map((o) => ({ ...o, icon: o.value.notebookId ? "notebook" : o.indent ? "folder" : "library" })));
}

/* ---------- actions ---------- */
const now = () => Date.now();
function currentFolderId(): string | null {
  const s = state.scope;
  if (s.kind === "folder") return s.id;
  if (s.kind === "notebook") return null;
  return null;
}

async function newPage(kind: "text" | "ink", paged = false, init: Partial<Note> = {}): Promise<Note> {
  const s = state.scope;
  const t = now();
  const n: Note = {
    id: uid(), kind, body: "", ink: kind === "ink" ? newInkDoc(paged ? "paged" : "infinite") : undefined,
    folderId: s.kind === "folder" ? s.id : null, notebookId: s.kind === "notebook" ? s.id : null,
    pinned: false, createdAt: t, updatedAt: t, deletedAt: null,
    ...init,
  };
  if (s.kind === "trash") { state.scope = { kind: "folder", id: null }; }
  // While the app is dark, new ink pages start on black paper (a setting in Appearance).
  if (n.ink && n.ink.paper === "cream" && !n.ink.sheets.some((sh) => sh.pdf) && isDark() && darkPaper()) n.ink = { ...n.ink, paper: "black" };
  state.notes.push(n);
  state.query = ""; state.tag = null;
  state.activeId = n.id;
  state.preview = false;
  await persist(n);
  render();
  (document.getElementById("body") as HTMLTextAreaElement | null)?.focus();
  return n;
}

async function newSetupPage() {
  const ink = await askPageSetup();
  if (ink) await newPage("ink", false, { ink });
}

function pickFile(accept: string): Promise<File | undefined> {
  return new Promise((resolve) => {
    const i = document.createElement("input");
    i.type = "file";
    i.accept = accept;
    i.onchange = () => resolve(i.files?.[0]);
    i.click();
  });
}

async function importPdfPage() {
  const f = await pickFile("application/pdf,.pdf");
  if (!f) return;
  const sheets = await busy("Importing PDF", (say) => importPdf(f, (d, t) => say(`Page ${d} of ${t}`)));
  if (!sheets?.length) return;
  await newPage("ink", true, { title: f.name.replace(/\.pdf$/i, ""), ink: { ...newInkDoc("paged", undefined, loadPrefs().flow), sheets } });
}

async function newNotebook(folderId: string | null = currentFolderId()) {
  const name = await askText("New notebook", "", { placeholder: "Notebook name" });
  if (!name) return;
  const b: Notebook = { id: uid(), name, color: NB_COLORS[state.notebooks.length % NB_COLORS.length], folderId, order: notebooksIn(folderId).length, updatedAt: now(), deletedAt: null };
  state.notebooks.push(b);
  await saveNotebook(b);
  state.scope = { kind: "notebook", id: b.id };
  render();
}
/* ---------- quick capture ---------- */
async function quickFolder(): Promise<Folder> {
  const found = state.folders.find((f) => !f.deletedAt && f.parentId === null && f.name === QUICK_FOLDER);
  if (found) return found;
  const f: Folder = { id: uid(), name: QUICK_FOLDER, parentId: null, updatedAt: now(), deletedAt: null, color: "#f5a524", cover: "glow" };
  state.folders.push(f);
  await saveFolder(f);
  return f;
}
async function quickNote(as: QuickKind = quickKind()) {
  const f = await quickFolder();
  document.querySelector(".shell")?.classList.remove("drawer");
  state.scope = { kind: "folder", id: f.id };
  if (as === "text") {
    await newPage("text", false, { body: `# ${quickTitle()}\n\n`, folderId: f.id, notebookId: null });
    const ta = document.getElementById("body") as HTMLTextAreaElement | null;
    ta?.setSelectionRange(ta.value.length, ta.value.length);
  } else {
    await newPage("ink", false, { ink: newInkDoc("infinite"), folderId: f.id, notebookId: null });
  }
}
function quickTask() {
  document.querySelector(".shell")?.classList.remove("drawer");
  state.activeId = null;
  go({ kind: "tasks", view: "today" });
  requestAnimationFrame(() => document.getElementById("qadd")?.focus());
}
async function runQuick(a: QuickAction | null) {
  if (!a) return;
  if (a.kind === "task") quickTask();
  else if (a.kind === "tasks") { document.querySelector(".shell")?.classList.remove("drawer"); state.activeId = null; go({ kind: "tasks", view: "today" }); }
  else await quickNote(a.as);
}

async function newFolder() {
  const name = await askText("New folder", "", { placeholder: "Folder name" });
  if (!name) return;
  const f: Folder = { id: uid(), name, parentId: currentFolderId(), updatedAt: now(), deletedAt: null };
  state.folders.push(f);
  await saveFolder(f);
  render();
}

async function touchPage(n: Note, patch: Partial<Note>) {
  Object.assign(n, patch, { updatedAt: now() });
  await persist(n);
}

function labelMenu(pages: Note[], x: number, y: number) {
  const cur = pages.length === 1 ? pages[0].label : undefined;
  popMenu(x, y, [
    ...LABELS.map(([id, name]): MenuItem => [name + (cur === id ? " ✓" : ""), () => setLabel(pages, id), false, `label-${id}`]),
    ["No label", () => setLabel(pages, undefined), false, "close"],
  ]);
}
async function setLabel(pages: Note[], label: string | undefined) {
  for (const n of pages) await touchPage(n, { label });
  render(["list"]);
}
async function duplicatePage(n: Note) {
  const t = now();
  const copy: Note = { ...structuredClone(n), id: uid(), title: `${pageTitle(n)} copy`, pinned: false, createdAt: t, updatedAt: t, deletedAt: null, autoKey: undefined };
  if (copy.kind === "text") { const lines = copy.body.split("\n"); if (/^#\s/.test(lines[0] ?? "")) { lines[0] = `# ${pageTitle(n)} copy`; copy.body = lines.join("\n"); copy.title = undefined; } }
  state.notes.push(copy);
  await persist(copy);
  render(["side", "list"]);
  toast(`Duplicated as “${pageTitle(copy)}”`);
}
async function selectionAct(act: string, anchor: HTMLElement) {
  const sel = state.sel!;
  const pages = state.notes.filter((n) => sel.has(n.id));
  if (act === "done") state.sel = null;
  else if (act === "all") {
    const ids = [...document.querySelectorAll<HTMLElement>("#list .card.page[data-open]")].map((c) => c.dataset.open!);
    state.sel = ids.every((id) => sel.has(id)) ? new Set() : new Set(ids);
  } else if (act === "move") {
    const d = await pickDestination({ notebooks: true });
    if (!d) return;
    for (const n of pages) await touchPage(n, { folderId: d.folderId, notebookId: d.notebookId });
    state.sel = null;
    toast(`Moved ${pages.length} page${pages.length === 1 ? "" : "s"}`);
  } else if (act === "pin") {
    const pin = pages.some((n) => !n.pinned);
    for (const n of pages) await touchPage(n, { pinned: pin });
  } else if (act === "label") {
    const r = anchor.getBoundingClientRect();
    return labelMenu(pages, r.left, r.top - 8 - 8 * 36);
  } else if (act === "trash") {
    if (!(await ask(`Move ${pages.length} page${pages.length === 1 ? "" : "s"} to the trash?`, { message: "You can restore them from Trash.", ok: "Move to trash", danger: true }))) return;
    for (const n of pages) await touchPage(n, { deletedAt: now() });
    if (state.activeId && sel.has(state.activeId)) state.activeId = null;
    state.sel = null;
    return render();
  }
  render(["side", "list"]);
}
function viewMenu(x: number, y: number) {
  const mark = (on: boolean) => (on ? "check" : "blank");
  popMenu(x, y, [
    ["Sort by date edited", () => { localStorage.setItem("bobbywriter.sort", "edited"); render(["list"]); }, false, mark(sortBy() === "edited")],
    ["Sort by date created", () => { localStorage.setItem("bobbywriter.sort", "created"); render(["list"]); }, false, mark(sortBy() === "created")],
    ["Sort by title", () => { localStorage.setItem("bobbywriter.sort", "title"); render(["list"]); }, false, mark(sortBy() === "title")],
    ["Cards", () => { localStorage.setItem("bobbywriter.view", "cards"); render(["list"]); }, false, viewMode() === "cards" ? "check" : "listView"],
    ["Grid", () => { localStorage.setItem("bobbywriter.view", "grid"); render(["list"]); }, false, viewMode() === "grid" ? "check" : "grid"],
    ["Compact list", () => { localStorage.setItem("bobbywriter.view", "compact"); render(["list"]); }, false, viewMode() === "compact" ? "check" : "menu"],
  ]);
  document.querySelector(".ctx button:nth-child(4)")?.classList.add("sep");
}

async function movePage(n: Note) {
  const d = await pickDestination({ notebooks: true });
  if (!d) return;
  await touchPage(n, { folderId: d.folderId, notebookId: d.notebookId });
  render(["side", "list"]);
}

async function pageMenu(id: string, x: number, y: number) {
  const n = state.notes.find((p) => p.id === id);
  if (!n) return;
  popMenu(x, y, n.deletedAt !== null ? [
    ["Restore", () => restore(n)],
    ["Delete forever", () => purge(n), true],
  ] : [
    ["Rename", async () => { const t = await askText("Rename page", n.title ?? pageTitle(n), { ok: "Rename" }); if (t !== null) { await touchPage(n, { title: t }); render(["list", "bar"]); } }],
    [n.pinned ? "Unpin" : "Pin", async () => { await touchPage(n, { pinned: !n.pinned }); render(["list", "bar"]); }],
    ["Label…", () => labelMenu([n], x, y), false, "label"],
    ["Duplicate", () => duplicatePage(n), false, "duplicate"],
    ["Select", () => { state.sel = new Set([n.id]); render(["list"]); }, false, "select"],
    ["Move…", () => movePage(n)],
    ...listSpaces().filter((sp) => sp.id !== activeSpace().id).map((sp): MenuItem => [`Move to ${sp.name}`, () => moveToSpace(n, sp)]),
    ["Share as PDF", () => sharePdf([n], pageTitle(n)), false, "share"],
    ...(n.kind === "text" ? [["Share as Markdown", () => saveFile(fileName(pageTitle(n), "md"), new Blob([n.body], { type: "text/markdown" })), false, "file"] as MenuItem] : []),
    ["Move to trash", () => trash(n), true],
  ]);
}
/* ---------- spaces ---------- */
/** Save anything still waiting on a timer, so it lands in the space it belongs to. */
async function flushEdits() {
  clearTimeout(saveTimer);
  clearTimeout(saveTimer2);
  ink?.destroy(); ink = null; inkFor = null;
  ink2?.destroy(); ink2 = null; ink2For = null;
  const a = active(), b = splitPage();
  if (a && a.kind === "text") await saveNote(a);
  if (b && b.kind === "text") await saveNote(b);
  await new Promise((r) => setTimeout(r, 120));
}

async function switchSpace(id: string) {
  if (id === activeSpace().id) return;
  if (rec.recording) return void tell("Stop the recording first", "It is saved to the page you are on, in this space.");
  await whenSyncIdle();
  await flushEdits();
  stopPlayback();
  document.querySelector(".shell")?.classList.remove("drawer");
  setActiveSpace(id);
  useSpaceDb(id);
  Object.assign(state, { activeId: null, splitId: null, scope: { kind: "folder", id: null }, tag: null, query: "", preview: false, tapes: false });
  [state.notes, state.folders, state.notebooks] = await Promise.all([loadNotes(), loadFolders(), loadNotebooks()]);
  resetSyncInfo();
  render();
  startAutoSync(reloadAll);
  refreshReminders();
  setTimeout(() => indexer.scanAll(), 1500);
}

const spaceHooks: SpaceHooks = {
  switchTo: switchSpace,
  async add(name) { const sp = addSpace(name); await switchSpace(sp.id); },
  rename(id, name) { updateSpace(id, { name }); render(["side"]); },
  async remove(id) {
    if (activeSpace().id === id) await switchSpace("personal");
    await dropSpaceDb(id);
    removeSpace(id);
    render(["side"]);
  },
};

/** Move a page (with its images, PDF pages and recordings) to another space. */
async function moveToSpace(n: Note, sp: Space) {
  if (state.activeId === n.id) await flushEdits();
  const ids = [...(n.ink ? blobIds(normalizeInk(n.ink)) : []), ...(n.audio ?? []).map((a) => a.blob)];
  for (const id of ids) {
    const b = await getBlob(id);
    if (b) await putBlobIn(sp.id, b);
  }
  await saveNoteIn(sp.id, { ...n, folderId: null, notebookId: null, updatedAt: now(), movedOut: undefined });
  // A stub stays here so this space's Drive copy is removed on the next sync.
  await touchPage(n, { deletedAt: now(), movedOut: true });
  if (state.activeId === n.id) state.activeId = null;
  if (state.splitId === n.id) state.splitId = null;
  render();
  await tell(`Moved to ${sp.name}`, `"${pageTitle(n)}" is now at the top level of ${sp.name}.`);
}

/** Share one PDF of these pages (a page or a whole notebook). */
async function sharePdf(pages: Note[], title: string) {
  if (!pages.length) return void tell("Nothing to export", "This notebook has no pages yet.");
  const blob = await busy("Making PDF", (say) => pdfOf(pages.map((p) => ({ note: p, title: pageTitle(p) })), (i, t) => say(t > 1 ? `Page ${i} of ${t}` : "Drawing the page…")));
  if (blob) await saveFile(fileName(title, "pdf"), blob);
}

async function trash(n: Note) {
  await touchPage(n, { deletedAt: now() });
  if (state.activeId === n.id) state.activeId = null;
  render();
}
async function restore(n: Note) {
  const patch: Partial<Note> = { deletedAt: null };
  if (n.notebookId && !liveNotebooks().some((b) => b.id === n.notebookId)) patch.notebookId = null;
  if (n.folderId && !liveFolders().some((f) => f.id === n.folderId)) patch.folderId = null;
  await touchPage(n, patch);
  if (state.activeId === n.id) state.activeId = null;
  render();
}
async function purge(n: Note) {
  if (!(await ask("Delete this page forever?", { message: "It cannot be restored.", ok: "Delete", danger: true }))) return;
  state.notes = state.notes.filter((x) => x.id !== n.id);
  await purgeNote(n.id);
  await dropBlobs(n);
  if (state.activeId === n.id) state.activeId = null;
  render();
}

/** Remove attachments that no remaining page uses. Call after removing the page from state. */
async function dropBlobs(n: Pick<Note, "ink" | "audio">) {
  const used = new Set<string>();
  for (const p of state.notes) {
    if (p.ink) blobIds(normalizeInk(p.ink)).forEach((id) => used.add(id));
    p.audio?.forEach((a) => used.add(a.blob));
  }
  const mine = [...(n.ink ? blobIds(normalizeInk(n.ink)) : []), ...(n.audio ?? []).map((a) => a.blob)];
  for (const id of mine) if (!used.has(id)) await deleteBlob(id);
}

async function folderMenu(id: string, x: number, y: number) {
  const f = folderOf(id);
  if (!f) return;
  popMenu(x, y, [
    ["Rename", async () => { const t = await askText("Rename folder", f.name, { ok: "Rename" }); if (t) { f.name = t; f.updatedAt = now(); await saveFolder(f); render(); } }],
    ["Cover…", async () => {
      const c = await chooseTiles<string>("Folder color", [{ label: "None", value: "none", on: !f.color }, ...NB_COLORS.map((v, i) => ({ label: NB_COLOR_NAMES[i], value: v, on: v === f.color }))], (v) => (v === "none" ? `<i class="sw none"></i>` : `<i class="sw" style="background:${v}"></i>`));
      if (!c) return;
      if (c === "none") { delete f.color; delete f.cover; f.updatedAt = now(); await saveFolder(f); render(); return; }
      f.color = c;
      const t = await chooseTiles<string>("Folder texture", COVERS.map(([value, label]) => ({ label, value, on: value === (f.cover ?? "plain") })), (v) => `<i class="fv cover-${v}" style="--nb:${c}"><span class="cover"></span></i>`);
      if (t) f.cover = t;
      f.updatedAt = now(); await saveFolder(f); render();
    }, false, "cover"],
    ["Move…", async () => {
      const d = await pickDestination({ notebooks: false, exclude: descendants(f.id) });
      if (!d) return;
      f.parentId = d.folderId; f.updatedAt = now(); await saveFolder(f); render();
    }],
    ["Delete folder (keeps contents)", async () => {
      if (!(await ask(`Delete folder "${f.name}"?`, { message: "Its contents move up one level.", ok: "Delete folder", danger: true }))) return;
      for (const c of state.folders) if (c.parentId === f.id) { c.parentId = f.parentId; c.updatedAt = now(); await saveFolder(c); }
      for (const b of state.notebooks) if (b.folderId === f.id) { b.folderId = f.parentId; b.updatedAt = now(); await saveNotebook(b); }
      for (const p of state.notes) if (p.folderId === f.id && p.notebookId === null) { p.folderId = f.parentId; await persist(p); }
      f.deletedAt = now(); await saveFolder(f);
      if (state.scope.kind === "folder" && state.scope.id === f.id) state.scope = { kind: "folder", id: f.parentId };
      render();
    }, true],
  ]);
}
async function notebookMenu(id: string, x: number, y: number) {
  const b = notebookOf(id);
  if (!b) return;
  popMenu(x, y, [
    ["Rename", async () => { const t = await askText("Rename notebook", b.name, { ok: "Rename" }); if (t) { b.name = t; b.updatedAt = now(); await saveNotebook(b); render(); } }],
    ["Change color", async () => {
      const c = await chooseTiles("Cover color", NB_COLORS.map((v, i) => ({ label: NB_COLOR_NAMES[i], value: v, on: v === b.color })), (v) => `<i class="sw" style="background:${v}"></i>`);
      if (c) { b.color = c; b.updatedAt = now(); await saveNotebook(b); render(); }
    }],
    ["Change cover", async () => {
      const c = await chooseTiles<string>("Cover style", COVERS.map(([value, label]) => ({ label, value, on: value === (b.cover ?? "plain") })), (v) => `<i class="cv cover-${v}" style="--nb:${b.color}"></i>`);
      if (c) { b.cover = c; b.updatedAt = now(); await saveNotebook(b); render(); }
    }],
    ["Move…", async () => {
      const d = await pickDestination({ notebooks: false });
      if (!d) return;
      b.folderId = d.folderId; b.updatedAt = now(); await saveNotebook(b); render();
    }],
    ["Export as PDF", () => sharePdf(pagesOf(b.id), b.name), false, "share"],
    ["Delete notebook and its pages", async () => {
      const pages = pagesOf(b.id);
      if (!(await ask(`Delete "${b.name}"?`, { message: pages.length ? `Its ${pages.length === 1 ? "page moves" : `${pages.length} pages move`} to the trash.` : "It has no pages.", ok: "Delete notebook", danger: true }))) return;
      for (const p of pages) await touchPage(p, { deletedAt: now() });
      b.deletedAt = now(); await saveNotebook(b);
      if (state.scope.kind === "notebook" && state.scope.id === b.id) state.scope = { kind: "folder", id: b.folderId };
      if (state.activeId && pages.some((p) => p.id === state.activeId)) state.activeId = null;
      render();
    }, true],
  ]);
}

function openNew(x: number, y: number) {
  const s = state.scope;
  const items: MenuItem[] = [
    ["Notebook page…", newSetupPage, false, "notebook"],
    ["Freeform canvas", () => void newPage("ink"), false, "freeform"],
    ["Text note", () => void newPage("text"), false, "note"],
    ["Import PDF", importPdfPage, false, "import"],
  ];
  if (s.kind !== "notebook") {
    items.push(["New notebook", newNotebook, false, "notebook"], ["New folder", newFolder, false, "folder"]);
  }
  popMenu(x, y, items);
}

/* ---------- events ---------- */
let saveTimer: number | undefined;
let linkTimer: number | undefined;
let saveTimer2: number | undefined;
const indexer = new Indexer(() => state.notes, (n) => { if (!n.title) render(n.id === state.activeId ? ["list", "bar"] : ["list"]); });
addEventListener("bw-reindex", () => indexer.scanAll());
addEventListener("bw-sync", () => render(["side"]));
setInterval(() => { if (syncInfo.at) render(["side"]); }, 60_000);
root.addEventListener("input", (e) => {
  const t = e.target as HTMLElement;
  const n = active();
  if (t.id === "qadd") {
    const v = (t as HTMLInputElement).value;
    quick = v.trim() ? parseQuick(v, today()) : null;
    const chips = document.getElementById("qchips");
    if (chips) chips.innerHTML = quick ? quickChips(quick, today()) : "";
    return;
  }
  if (t.id === "search") {
    state.query = (t as HTMLInputElement).value;
    render(["list"]);
  } else if (t.id === "body" && n) {
    n.body = (t as HTMLTextAreaElement).value;
    n.updatedAt = now();
    clearTimeout(saveTimer);
    saveTimer = window.setTimeout(() => persist(n), 300);
    render(["list", "side"]);
    updateSuggest();
    clearTimeout(linkTimer);
    linkTimer = window.setTimeout(() => render(["bar"]), 600);
  } else if (t.id === "body2") {
    const p = splitPage();
    if (!p) return;
    p.body = (t as HTMLTextAreaElement).value;
    p.updatedAt = now();
    clearTimeout(saveTimer2);
    saveTimer2 = window.setTimeout(() => persist(p), 300);
    render(["list", "side"]);
    const st = document.querySelector("#ed-split .sp-title");
    if (st) st.textContent = pageTitle(p);
  } else if (t.id === "title" && n) {
    n.title = (t as HTMLInputElement).value;
    n.updatedAt = now();
    clearTimeout(saveTimer);
    saveTimer = window.setTimeout(() => persist(n), 300);
    render(["list"]);
  }
});

root.addEventListener("submit", async (e) => {
  const f = e.target as HTMLFormElement;
  if (!f.classList.contains("qadd")) return;
  e.preventDefault();
  const box = f.querySelector<HTMLInputElement>("#qadd")!;
  const v = box.value;
  box.value = "";
  await addQuickTask(v);
});

root.addEventListener("change", async (e) => {
  const t = e.target as HTMLInputElement;
  const n = active();
  if (t instanceof HTMLInputElement && t.type === "checkbox" && n && t.dataset.line) {
    await touchPage(n, { body: completeTask(n.body, Number(t.dataset.line), today()) });
    render(["side"]);
    render(["list", "body"]);
  }
});

/* ---------- recordings ---------- */
const rec = new Recorder();
const player = new Audio();
let playing: Recording | null = null;
let recTick = 0;

async function toggleRecording(n: Note) {
  if (!rec.recording) {
    try {
      await rec.start();
    } catch (e) {
      return void tell("Could not start recording", (e as Error).message);
    }
    recTick = window.setInterval(() => render(["bar"]), 1000);
    render(["bar"]);
    return;
  }
  clearInterval(recTick);
  const { blob, startedAt, duration } = await rec.stop();
  const id = await storeFile(blob);
  const r: Recording = { id: uid(), blob: id, name: `Recording ${new Date(startedAt).toLocaleString()}`, startedAt, duration, type: blob.type };
  await touchPage(n, { audio: [...(n.audio ?? []), r] });
  if (ink && inkFor === n.id) ink.audioSpans = spans(n);
  state.tapes = true;
  render(["list", "bar"]);
}

function stopPlayback() {
  player.pause();
  playing = null;
  ink?.setReplay(null, null);
  render(["bar"]);
}

async function play(n: Note, id: string) {
  const r = n.audio?.find((a) => a.id === id);
  if (!r) return;
  if (playing?.id === id) {
    if (player.paused) await player.play();
    else player.pause();
    return render(["bar"]);
  }
  const b = await getBlob(r.blob);
  if (!b) return void tell("Recording not on this device yet", "Sync to download it.");
  if (player.src) URL.revokeObjectURL(player.src);
  player.src = URL.createObjectURL(b.data);
  playing = r;
  await player.play();
  render(["bar"]);
}

player.addEventListener("timeupdate", () => {
  if (!playing) return;
  const ms = player.currentTime * 1000;
  ink?.setReplay(playing.startedAt, playing.startedAt + ms);
  const t = document.querySelector(`[data-time="${playing.id}"]`);
  if (t) t.textContent = `${fmtTime(ms)} / ${fmtTime(playing.duration)}`;
  const seek = document.querySelector<HTMLInputElement>(`[data-seek="${playing.id}"]`);
  if (seek && document.activeElement !== seek) seek.value = String(Math.round(ms));
});
player.addEventListener("ended", stopPlayback);

function tapeMenu(n: Note, id: string, r: DOMRect) {
  const a = n.audio?.find((x) => x.id === id);
  if (!a) return;
  popMenu(r.left, r.bottom + 4, [
    ["Rename", async () => {
      const t = await askText("Rename recording", a.name, { ok: "Rename" });
      if (t) { a.name = t; await touchPage(n, { audio: [...n.audio!] }); render(["bar"]); }
    }],
    ["Save audio file", async () => {
      const b = await getBlob(a.blob);
      if (b) await saveFile(`${a.name.replace(/[^\p{L}\p{N} _-]+/gu, "-")}.${a.type.includes("mp4") ? "m4a" : "webm"}`, b.data);
    }],
    ["Delete recording", async () => {
      if (!(await ask(`Delete "${a.name}"?`, { ok: "Delete", danger: true }))) return;
      if (playing?.id === a.id) stopPlayback();
      await touchPage(n, { audio: n.audio!.filter((x) => x.id !== a.id) });
      await dropBlobs({ audio: [a] });
      render(["list", "bar"]);
    }, true],
  ]);
}

root.addEventListener("input", (e) => {
  const t = e.target as HTMLInputElement;
  if (t.dataset.seek && playing?.id === t.dataset.seek) player.currentTime = Number(t.value) / 1000;
});

root.addEventListener("open-stylus", () => openStylus());

/* Tap writing, then play the recording from the moment it was written. */
root.addEventListener("ink-playfrom", async (e) => {
  const n = active();
  const t = (e as CustomEvent<{ t: number }>).detail.t;
  const r = n?.audio?.find((a) => t >= a.startedAt && t <= a.startedAt + a.duration);
  if (!n || !r) return;
  state.tapes = true;
  if (playing?.id !== r.id) await play(n, r.id);
  else if (player.paused) await player.play();
  player.currentTime = Math.max(0, (t - r.startedAt) / 1000 - 1);
  render(["bar"]);
});

/* ---------- OCR ---------- */
root.addEventListener("ink-ocr", async () => {
  const n = active();
  const src = ink?.ocrSource();
  if (!n || !ink || !src) return ink?.toast("Write something first");
  const read = (lang: HwLang) => busy("Convert to text", (say) => recognize(src.canvas, src.strokes, say, lang));
  let lang = hwLang();
  const res = await read(lang);
  if (res === undefined) return;
  const langSeg = () => `<div class="seg langs"><span class="hint">Handwriting in</span>${(["en", "ar"] as HwLang[]).map((l) => `<button data-lang="${l}" class="${l === lang ? "on" : ""}">${l === "en" ? "English" : "العربية"}</button>`).join("")}</div>`;
  const engineName = { mlkit: "On-device handwriting reader", browser: "Browser handwriting reader", tesseract: "Picture reader" };
  const s = sheet({
    title: "Converted text",
    sub: "Fix anything it got wrong, then pick what to do with it.",
    cls: "ocr",
    body: `${langSeg()}
      <textarea dir="auto" rows="8">${esc(res.text)}</textarea>
      <p class="hint engine">${engineName[res.engine]}${res.note ? `. ${esc(res.note)}` : ""}</p>`,
    foot: `<button data-a="copy">${icon("copy", 16)}<span>Copy</span></button><button data-a="box">${icon("text", 16)}<span>Text box</span></button><button data-a="note">${icon("note", 16)}<span>New note</span></button><span class="grow"></span><button data-a="save" class="primary">Save for search</button>`,
  });
  const ta = s.body.querySelector("textarea")!;
  s.el.addEventListener("click", async (e) => {
    const b = (e.target as HTMLElement).closest<HTMLElement>("button");
    if (b?.dataset.lang && b.dataset.lang !== lang) {
      lang = b.dataset.lang as HwLang;
      setHwLang(lang);
      s.wrap.hidden = true;
      const again = await read(lang);
      s.wrap.hidden = false;
      if (!again) return;
      ta.value = again.text;
      s.body.querySelector(".langs")!.outerHTML = langSeg();
      s.body.querySelector(".engine")!.textContent = `${engineName[again.engine]}${again.note ? `. ${again.note}` : ""}`;
      return;
    }
    const v = ta.value.trim();
    if (!b?.dataset.a || !v) return;
    if (b.dataset.a === "copy") { await navigator.clipboard?.writeText(v).catch(() => {}); b.querySelector("span")!.textContent = "Copied"; return; }
    s.close();
    if (b.dataset.a === "box") ink?.insertText(v);
    else if (b.dataset.a === "save") { await touchPage(n, { ocrText: v }); ink?.toast("Saved for search"); }
    else if (b.dataset.a === "note") {
      const t = await newPage("text");
      await touchPage(t, { body: `# ${pageTitle(n)}\n\n${v}` });
      render();
    }
  });
});

/* ---------- sync reload ---------- */
async function reloadAll() {
  const before = active();
  const stamp = before ? `${before.id}:${before.updatedAt}` : "";
  [state.notes, state.folders, state.notebooks] = await Promise.all([loadNotes(), loadFolders(), loadNotebooks()]);
  const after = active();
  if (state.activeId && (!after || after.deletedAt !== null)) state.activeId = null;
  render(["side", "list", "bar"]);
  refreshReminders();
  if (!after || `${after.id}:${after.updatedAt}` !== stamp) mountEditorBody(true);
  mountSplit(true);
}

function go(s: Scope) {
  document.querySelector(".shell")?.classList.remove("drawer");
  state.scope = s;
  state.tag = null;
  state.query = "";
  state.activeId = null;
  render();
}

root.addEventListener("click", async (e) => {
  const target = e.target as HTMLElement;
  const wl = target.closest<HTMLElement>("a.wl, [data-wl]");
  if (wl) {
    e.preventDefault();
    await followLink(wl.dataset.link ?? wl.dataset.wl!);
    return;
  }
  const tcheck = target.closest<HTMLElement>("[data-tcheck]");
  if (tcheck) { e.stopPropagation(); await checkTask(tcheck.dataset.tcheck!, tcheck.closest<HTMLElement>(".trow")); return; }
  const tview = target.closest<HTMLElement>("[data-tview]");
  if (tview) { state.scope = { kind: "tasks", view: tview.dataset.tview as TaskView }; render(["list", "side"]); return; }
  const trow = target.closest<HTMLElement>("[data-task]");
  if (trow) { openTaskSheet(trow.dataset.task!); return; }
  const tline = target.closest<HTMLElement>(".md [data-tline]");
  if (tline && state.activeId && !(target instanceof HTMLInputElement)) { openTaskSheet(`${state.activeId}:${tline.dataset.tline}`); return; }
  if (target.closest("#focuspill")) { openFocusSheet(); return; }
  const selBtn = target.closest<HTMLElement>("[data-sel]");
  if (selBtn && state.sel) { await selectionAct(selBtn.dataset.sel!, selBtn); return; }
  const lf = target.closest<HTMLElement>("[data-label-filter]");
  if (lf) { state.label = lf.dataset.labelFilter || null; render(["list"]); return; }
  if (target.closest("#viewopts")) { const r = target.closest("#viewopts")!.getBoundingClientRect(); viewMenu(r.right - 220, r.bottom + 4); return; }
  if (target.closest("#selmode")) { state.sel = state.sel ? null : new Set(); render(["list"]); return; }
  const pickCard = state.sel && target.closest<HTMLElement>("#list .card.page[data-open]");
  if (pickCard && !target.closest("[data-menu]")) {
    const id = pickCard.dataset.open!;
    if (state.sel!.has(id)) state.sel!.delete(id); else state.sel!.add(id);
    render(["list"]);
    return;
  }
  const menuBtn = target.closest<HTMLElement>("[data-menu]");
  if (menuBtn) {
    e.stopPropagation();
    const [kind, id] = menuBtn.dataset.menu!.split(":");
    const r = menuBtn.getBoundingClientRect();
    if (kind === "page") await pageMenu(id, r.left, r.bottom + 4);
    else if (kind === "folder") await folderMenu(id, r.left, r.bottom + 4);
    else await notebookMenu(id, r.left, r.bottom + 4);
    return;
  }
  const el = target.closest<HTMLElement>("button, [data-open], [data-go]");
  if (!el) {
    if (target.classList.contains("shell")) target.classList.remove("drawer");
    return;
  }
  const n = active();
  if (el.dataset.scope) go(JSON.parse(el.dataset.scope));
  else if (el.dataset.go) go(JSON.parse(el.dataset.go));
  else if (el.dataset.tag) {
    state.tag = state.tag === el.dataset.tag ? null : el.dataset.tag!;
    document.querySelector(".shell")!.classList.remove("drawer");
    state.activeId = null;
    render();
  } else if (el.dataset.open) {
    state.activeId = el.dataset.open;
    state.preview = false;
    render(["list", "bar", "body"]);
  } else if (el.id === "addtab") {
    void newNotebook(el.dataset.folder || null);
  } else if (el.id === "quicknote") {
    void quickNote();
  } else if (el.id === "new") {
    const r = el.getBoundingClientRect();
    openNew(r.left, r.bottom + 6);
  } else if (el.id === "empty-trash") {
    if (!(await ask("Empty the trash?", { message: "Everything in it is deleted forever.", ok: "Empty trash", danger: true }))) return;
    const gone = trashed();
    state.notes = state.notes.filter((x) => x.deletedAt === null);
    for (const p of gone) { await purgeNote(p.id); await dropBlobs(p); }
    state.activeId = null;
    render();
  } else if (el.id === "back") {
    state.activeId = null;
    render(["list", "bar", "body"]);
  } else if (el.id === "fullbtn" || el.id === "fullpill") {
    setFull(!state.full);
  } else if (el.id === "focus") {
    state.focus = !state.focus;
    render(["bar"]);
    document.querySelector(".shell")!.classList.toggle("focus", state.focus);
    window.dispatchEvent(new Event("resize"));
  } else if (el.id === "syncpill") {
    if (syncInfo.state === "off" || syncInfo.state === "error") { document.querySelector(".shell")!.classList.remove("drawer"); openSettings(reloadAll, spaceHooks); }
    else if (syncInfo.state !== "syncing") await runSync(true);
  } else if (el.id === "settings") { document.querySelector(".shell")!.classList.remove("drawer"); openSettings(reloadAll, spaceHooks); }
  else if (el.dataset.space) await switchSpace(el.dataset.space);
  else if (el.id === "drawer") document.querySelector(".shell")!.classList.toggle("drawer");
  else if (n && el.id === "rec") await toggleRecording(n);
  else if (n && el.id === "tapes") { state.tapes = !state.tapes; render(["bar"]); }
  else if (n && el.dataset.play) await play(n, el.dataset.play);
  else if (n && el.dataset.tmenu) tapeMenu(n, el.dataset.tmenu, el.getBoundingClientRect());
  else if (n && el.id === "move") await movePage(n);
  else if (n && el.id === "share") await sharePdf([n], pageTitle(n));
  else if (n && el.id === "split") {
    if (state.splitId) { state.splitId = null; render(); window.dispatchEvent(new Event("resize")); }
    else await openSplit();
  } else if (el.dataset.sp) {
    const p = splitPage();
    if (el.dataset.sp === "close" || !p) state.splitId = null;
    else if (el.dataset.sp === "swap") [state.activeId, state.splitId] = [p.id, state.activeId];
    else { state.activeId = p.id; state.splitId = null; }
    state.preview = false;
    render();
    window.dispatchEvent(new Event("resize"));
  }
  else if (n && el.id === "mode") {
    state.preview = !state.preview;
    render(["bar", "body"]);
  } else if (n && el.id === "pin") {
    await touchPage(n, { pinned: !n.pinned });
    render(["list", "bar"]);
  } else if (n && el.id === "trash") await trash(n);
  else if (n && el.id === "restore") await restore(n);
  else if (n && el.id === "purge") await purge(n);
});

root.addEventListener("keydown", (e) => {
  const box = document.getElementById("suggest");
  if ((e.target as HTMLElement).id === "body" && box && !box.hidden) {
    const first = box.querySelector<HTMLElement>("[data-pick]");
    if ((e.key === "Tab" || e.key === "Enter") && first) { e.preventDefault(); pickSuggestion(first.dataset.pick!); return; }
    if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); box.hidden = true; return; }
  }
});
root.addEventListener("focusout", (e) => { if ((e.target as HTMLElement).id === "body") setTimeout(() => { const b = document.getElementById("suggest"); if (b) b.hidden = true; }, 0); });
root.addEventListener("keydown", (e) => {
  const el = (e.target as HTMLElement).closest<HTMLElement>("[data-open], [data-go]");
  if (el && (e.key === "Enter" || e.key === " ") && (e.target as HTMLElement) === el) { e.preventDefault(); el.click(); }
});

addEventListener("keydown", (e) => {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "n") {
    e.preventDefault();
    if (e.shiftKey) void quickNote();
    else void newPage("text");
  }
});

setSaver(saveFile);

/** Android back: close a dialog, then the open page, then go up a level. */
onBackButton(() => {
  const menu = document.querySelector(".ctx");
  if (menu) { menu.remove(); return true; }
  if (closeTop()) return true;
  const shell = document.querySelector(".shell.drawer");
  if (shell) { shell.classList.remove("drawer"); return true; }
  if (state.activeId) { state.activeId = null; render(["list", "bar", "body"]); return true; }
  const up = parentScope();
  if (up && !sameScope(up)) { go(up); return true; }
  return false;
});

applyTheme();
watchSystemTheme();
initScreen();
addEventListener("ink-fullscreen", () => setFull(!state.full));
addEventListener("keydown", (e) => { if (e.key === "Escape" && state.full && !document.querySelector(".sheet, .ink-pop:not([hidden])")) setFull(false); });
enableTabSwipe();
enableTabDrag(root, async (ids) => {
  for (const [i, id] of ids.entries()) {
    const b = notebookOf(id);
    if (b && b.order !== i) { b.order = i; b.updatedAt = now(); await saveNotebook(b); }
  }
  render(["list"]);
}, (id, x, y) => void notebookMenu(id, x, y));

(async () => {
  [state.notes, state.folders, state.notebooks] = await Promise.all([loadNotes(), loadFolders(), loadNotebooks()]);
  render();
  startAutoSync(reloadAll);
  refreshReminders();
  setTimeout(() => indexer.scanAll(), 5000);
  // Launcher (Android) and PWA shortcuts: Quick note, New task.
  onAppUrl((url) => void runQuick(parseQuickLink(url)));
  const startLink = (await launchUrl().catch(() => null)) ?? (/[?&](quick|task)=/.test(location.search) ? location.href : null);
  if (startLink) {
    await runQuick(parseQuickLink(startLink));
    if (location.search) history.replaceState(null, "", location.pathname);
  }
  if (!isNative() && "serviceWorker" in navigator && location.protocol.startsWith("http")) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
})();
