import "@fontsource/permanent-marker/latin-400.css";
import "./styles.css";
import "./ink/ink.css";
import { loadFolders, loadNotebooks, loadNotes, purgeNote, saveFolder, saveNotebook, saveNote, uid } from "./db";
import { InkEditor } from "./ink/editor";
import { inkThumb, newInkDoc, normalizeInk } from "./ink/doc";
import { extractTags, renderMarkdown, titleOf, toggleTask } from "./markdown";
import type { Folder, Note, Notebook } from "./types";

type Scope = { kind: "all" } | { kind: "folder"; id: string | null } | { kind: "notebook"; id: string } | { kind: "trash" };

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
};

const NB_COLORS = ["#3a70b8", "#e5484d", "#2fa84f", "#f5a524", "#6e56cf", "#e93d82", "#0f9d8a", "#8b5e3c"];
const root = document.getElementById("app")!;
const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

/* ---------- queries ---------- */
const livePages = () => state.notes.filter((n) => n.deletedAt === null);
const liveFolders = () => state.folders.filter((f) => f.deletedAt === null);
const liveNotebooks = () => state.notebooks.filter((b) => b.deletedAt === null);
const active = () => state.notes.find((n) => n.id === state.activeId) ?? null;
const folderOf = (id: string | null) => state.folders.find((f) => f.id === id);
const notebookOf = (id: string | null) => state.notebooks.find((b) => b.id === id);
const pageTitle = (n: Note) => n.title?.trim() || (n.kind === "ink" ? "Freeform page" : titleOf(n.body) || "Empty note");
const childFolders = (p: string | null) => liveFolders().filter((f) => f.parentId === p).sort((a, b) => a.name.localeCompare(b.name));
const notebooksIn = (p: string | null) => liveNotebooks().filter((b) => b.folderId === p).sort((a, b) => a.name.localeCompare(b.name));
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
const searchText = (n: Note) => (pageTitle(n) + " " + (n.kind === "text" ? n.body : "")).toLowerCase();

/* ---------- sidebar ---------- */
const sameScope = (s: Scope) => JSON.stringify(s) === JSON.stringify(state.scope);

function treeHtml(parent: string | null, depth: number): string {
  const pad = `style="padding-inline-start:${10 + depth * 14}px"`;
  let out = "";
  for (const f of childFolders(parent)) {
    const s: Scope = { kind: "folder", id: f.id };
    out += `<button class="nav${sameScope(s) && !state.tag ? " on" : ""}" ${pad} data-scope='${esc(JSON.stringify(s))}'><span>📁 ${esc(f.name)}</span><em>${folderCount(f.id)}</em></button>`;
    out += treeHtml(f.id, depth + 1);
  }
  for (const b of notebooksIn(parent)) {
    const s: Scope = { kind: "notebook", id: b.id };
    out += `<button class="nav${sameScope(s) && !state.tag ? " on" : ""}" ${pad} data-scope='${esc(JSON.stringify(s))}'><span><i class="dot" style="background:${b.color}"></i> ${esc(b.name)}</span><em>${pagesOf(b.id).length}</em></button>`;
  }
  return out;
}

function sidebarHtml(): string {
  const item = (label: string, s: Scope, count: number, icon: string) =>
    `<button class="nav${sameScope(s) && !state.tag ? " on" : ""}" data-scope='${esc(JSON.stringify(s))}'><span>${icon} ${esc(label)}</span><em>${count}</em></button>`;
  const tags = allTags()
    .map(([t, c]) => `<button class="chip${state.tag === t ? " on" : ""}" data-tag="${esc(t)}">#${esc(t)} <em>${c}</em></button>`)
    .join("");
  return `
    <div class="brand"><img src="./icon-64.png" alt="" width="28" height="28"> BobbyWriter</div>
    ${item("Library", { kind: "folder", id: null }, folderCount0(), "🏠")}
    ${treeHtml(null, 1)}
    ${item("All pages", { kind: "all" }, livePages().length, "◉")}
    <div class="label">Tags</div>
    <div class="chips">${tags || '<div class="empty-s">Type #tag inside a text note</div>'}</div>
    ${item("Trash", { kind: "trash" }, state.notes.filter((n) => n.deletedAt !== null).length, "⌫")}`;
}
const folderCount0 = () => childFolders(null).length + notebooksIn(null).length + loosePages(null).length;

/* ---------- list ---------- */
function scopeTitle(): string {
  const s = state.scope;
  if (state.query.trim()) return "Search";
  if (state.tag) return `#${state.tag}`;
  if (s.kind === "all") return "All pages";
  if (s.kind === "trash") return "Trash";
  if (s.kind === "notebook") return notebookOf(s.id)?.name ?? "Notebook";
  return s.id ? folderOf(s.id)?.name ?? "Folder" : "Library";
}
function parentScope(): Scope | null {
  const s = state.scope;
  if (s.kind === "folder") return s.id ? { kind: "folder", id: folderOf(s.id)?.parentId ?? null } : null;
  if (s.kind === "notebook") return { kind: "folder", id: notebookOf(s.id)?.folderId ?? null };
  return s.kind === "all" || s.kind === "trash" ? { kind: "folder", id: null } : null;
}

function pageCard(n: Note, showWhere: boolean): string {
  const where = showWhere ? (n.notebookId ? `📓 ${notebookOf(n.notebookId)?.name ?? ""}` : path(n.folderId)) : "";
  const visual =
    n.kind === "ink"
      ? `<img class="thumb" alt="" src="${inkThumb(n.id + ":" + n.updatedAt, normalizeInk(n.ink))}">`
      : `<span class="prev" dir="auto">${esc(n.body.split("\n").slice(1).join(" ").replace(/\s+/g, " ").trim().slice(0, 110))}</span>`;
  return `<div class="card${n.id === state.activeId ? " on" : ""}" data-open="${n.id}" role="button" tabindex="0">
      <div class="ctext"><strong dir="auto">${n.pinned ? "📌 " : ""}${n.kind === "ink" ? "✍️ " : ""}${esc(pageTitle(n))}</strong>${visual}
      <small>${where ? esc(where) + " · " : ""}${new Date(n.updatedAt).toLocaleDateString()}</small></div>
      <button class="dots" data-menu="page:${n.id}" title="More">⋯</button></div>`;
}
const folderCard = (f: Folder) =>
  `<div class="card folder" data-go='${esc(JSON.stringify({ kind: "folder", id: f.id }))}' role="button" tabindex="0"><div class="ctext"><strong>📁 ${esc(f.name)}</strong><small>${folderCount(f.id)} items</small></div><button class="dots" data-menu="folder:${f.id}">⋯</button></div>`;
const notebookCard = (b: Notebook) =>
  `<div class="card notebook" style="--nb:${b.color}" data-go='${esc(JSON.stringify({ kind: "notebook", id: b.id }))}' role="button" tabindex="0"><div class="cover"></div><div class="ctext"><strong>${esc(b.name)}</strong><small>${pagesOf(b.id).length} pages</small></div><button class="dots" data-menu="notebook:${b.id}">⋯</button></div>`;

function listHtml(): string {
  const q = state.query.trim().toLowerCase();
  const s = state.scope;
  let cards = "";
  let flat: Note[] | null = null;
  if (q || state.tag) {
    flat = livePages().filter((n) => (!q || searchText(n).includes(q)) && (!state.tag || (n.kind === "text" && extractTags(n.body).includes(state.tag)))).sort(sortRecent);
  } else if (s.kind === "all") flat = livePages().sort(sortRecent);
  else if (s.kind === "trash") flat = state.notes.filter((n) => n.deletedAt !== null).sort((a, b) => (b.deletedAt ?? 0) - (a.deletedAt ?? 0));
  if (flat) cards = flat.map((n) => pageCard(n, true)).join("");
  else if (s.kind === "notebook") cards = pagesOf(s.id).map((n) => pageCard(n, false)).join("");
  else if (s.kind === "folder") {
    cards = childFolders(s.id).map(folderCard).join("") + notebooksIn(s.id).map(notebookCard).join("") + loosePages(s.id).sort(sortRecent).map((n) => pageCard(n, false)).join("");
  }
  const up = parentScope();
  const sub = s.kind === "folder" ? path(s.id) : s.kind === "notebook" ? `📓 in ${path(notebookOf(s.id)?.folderId ?? null)}` : "";
  return `
    <div class="bar">
      ${up && !flat ? `<button id="up" title="Up one level" data-go='${esc(JSON.stringify(up))}'>‹</button>` : ""}
      <input id="search" type="search" dir="auto" placeholder="Search all pages" value="${esc(state.query)}" />
      ${s.kind === "trash" ? '<button class="danger" id="empty-trash">Empty</button>' : '<button class="primary" id="new" title="New (Ctrl+N)">+ New</button>'}
    </div>
    <div class="crumb"><strong>${esc(scopeTitle())}</strong>${sub ? `<span>${esc(sub)}</span>` : ""}</div>
    <div class="cards">${cards || '<div class="empty">Nothing here yet.<br>Tap + New to start.</div>'}</div>`;
}

/* ---------- editor ---------- */
let ink: InkEditor | null = null;
let inkFor: string | null = null;

function editorBarHtml(): string {
  const n = active();
  if (!n) return "";
  const trashed = n.deletedAt !== null;
  const common = `<button class="back" id="back" title="Back">‹</button>`;
  if (trashed) return `${common}<strong class="grow ttl" dir="auto">${esc(pageTitle(n))}</strong><button id="restore">Restore</button><button class="danger" id="purge">Delete forever</button>`;
  const title = n.kind === "ink" ? `<input id="title" class="ttl grow" dir="auto" placeholder="Page title" value="${esc(n.title ?? "")}">` : '<span class="grow"></span>';
  return `${common}${title}
    <button id="focus" class="${state.focus ? "on" : ""}" title="Hide the side panels">⤢</button>
    <button id="move" title="Move to a notebook or folder">Move</button>
    <button id="pin" class="${n.pinned ? "on" : ""}">Pin</button>
    ${n.kind === "text" ? `<button id="mode">${state.preview ? "Edit" : "Preview"}</button>` : ""}
    <button class="danger" id="trash">Trash</button>`;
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
    ink = new InkEditor(host, normalizeInk(n.ink), (doc) => {
      n.ink = doc;
      n.updatedAt = Date.now();
      void saveNote(n);
      render(["list"]);
    });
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
    root.innerHTML = '<div class="shell"><aside id="side"></aside><section id="list"></section><main id="editor"><div class="bar" id="ed-bar"></div><div id="ed-body"></div></main></div>';
  }
  const shell = root.firstElementChild as HTMLElement;
  shell.classList.toggle("has-note", !!state.activeId);
  shell.classList.toggle("focus", state.focus && !!state.activeId);
  const has = (p: Part) => parts.includes(p);
  if (has("side")) document.getElementById("side")!.innerHTML = sidebarHtml();
  if (has("list")) {
    const searching = document.activeElement?.id === "search";
    document.getElementById("list")!.innerHTML = listHtml();
    if (searching) {
      const s = document.getElementById("search") as HTMLInputElement;
      s.focus();
      s.setSelectionRange(s.value.length, s.value.length);
    }
  }
  if (has("bar")) {
    const bar = document.getElementById("ed-bar")!;
    bar.hidden = !state.activeId;
    if (document.activeElement?.id !== "title") bar.innerHTML = editorBarHtml();
  }
  if (has("body")) mountEditorBody();
}

/* ---------- dialogs ---------- */
function popMenu(x: number, y: number, items: [string, () => void | Promise<void>, boolean?][]) {
  document.querySelector(".ctx")?.remove();
  const m = document.createElement("div");
  m.className = "ctx";
  items.forEach(([label, fn, danger]) => {
    const b = document.createElement("button");
    b.textContent = label;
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

function choose<T>(title: string, options: { label: string; value: T; indent?: number; hint?: string }[]): Promise<T | undefined> {
  return new Promise((resolve) => {
    const wrap = document.createElement("div");
    wrap.className = "modal";
    wrap.innerHTML = `<div class="sheet"><h3>${esc(title)}</h3><div class="opts">${options
      .map((o, i) => `<button data-i="${i}" style="padding-inline-start:${14 + (o.indent ?? 0) * 16}px">${esc(o.label)}${o.hint ? `<em>${esc(o.hint)}</em>` : ""}</button>`)
      .join("")}</div><button class="cancel">Cancel</button></div>`;
    document.body.appendChild(wrap);
    const done = (v: T | undefined) => { wrap.remove(); resolve(v); };
    wrap.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest<HTMLElement>("button");
      if (e.target === wrap || b?.classList.contains("cancel")) return done(undefined);
      if (b?.dataset.i) done(options[+b.dataset.i].value);
    });
  });
}

type Dest = { folderId: string | null; notebookId: string | null };
async function pickDestination(opts: { notebooks: boolean; exclude?: Set<string> }): Promise<Dest | undefined> {
  const list: { label: string; value: Dest; indent: number }[] = [{ label: "🏠 Library (top level)", value: { folderId: null, notebookId: null }, indent: 0 }];
  const walk = (parent: string | null, depth: number) => {
    if (opts.notebooks) for (const b of notebooksIn(parent)) list.push({ label: `📓 ${b.name}`, value: { folderId: null, notebookId: b.id }, indent: depth });
    for (const f of childFolders(parent)) {
      if (opts.exclude?.has(f.id)) continue;
      list.push({ label: `📁 ${f.name}`, value: { folderId: f.id, notebookId: null }, indent: depth });
      walk(f.id, depth + 1);
    }
  };
  walk(null, 1);
  return choose("Move to", list);
}

/* ---------- actions ---------- */
const now = () => Date.now();
function currentFolderId(): string | null {
  const s = state.scope;
  if (s.kind === "folder") return s.id;
  if (s.kind === "notebook") return null;
  return null;
}

async function newPage(kind: "text" | "ink") {
  const s = state.scope;
  const t = now();
  const n: Note = {
    id: uid(), kind, body: "", ink: kind === "ink" ? newInkDoc() : undefined,
    folderId: s.kind === "folder" ? s.id : null, notebookId: s.kind === "notebook" ? s.id : null,
    pinned: false, createdAt: t, updatedAt: t, deletedAt: null,
  };
  if (s.kind === "trash") { state.scope = { kind: "folder", id: null }; }
  state.notes.push(n);
  state.query = ""; state.tag = null;
  state.activeId = n.id;
  state.preview = false;
  await saveNote(n);
  render();
  (document.getElementById("body") as HTMLTextAreaElement | null)?.focus();
}

async function newNotebook() {
  const name = prompt("Notebook name")?.trim();
  if (!name) return;
  const b: Notebook = { id: uid(), name, color: NB_COLORS[state.notebooks.length % NB_COLORS.length], folderId: currentFolderId(), updatedAt: now(), deletedAt: null };
  state.notebooks.push(b);
  await saveNotebook(b);
  state.scope = { kind: "notebook", id: b.id };
  render();
}
async function newFolder() {
  const name = prompt("Folder name")?.trim();
  if (!name) return;
  const f: Folder = { id: uid(), name, parentId: currentFolderId(), updatedAt: now(), deletedAt: null };
  state.folders.push(f);
  await saveFolder(f);
  render();
}

async function touchPage(n: Note, patch: Partial<Note>) {
  Object.assign(n, patch, { updatedAt: now() });
  await saveNote(n);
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
    ["Rename", async () => { const t = prompt("Page name", n.title ?? pageTitle(n))?.trim(); if (t !== undefined) { await touchPage(n, { title: t }); render(["list", "bar"]); } }],
    [n.pinned ? "Unpin" : "Pin", async () => { await touchPage(n, { pinned: !n.pinned }); render(["list", "bar"]); }],
    ["Move…", () => movePage(n)],
    ["Move to trash", () => trash(n), true],
  ]);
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
  if (!confirm("Delete this page forever?")) return;
  state.notes = state.notes.filter((x) => x.id !== n.id);
  await purgeNote(n.id);
  if (state.activeId === n.id) state.activeId = null;
  render();
}

async function folderMenu(id: string, x: number, y: number) {
  const f = folderOf(id);
  if (!f) return;
  popMenu(x, y, [
    ["Rename", async () => { const t = prompt("Folder name", f.name)?.trim(); if (t) { f.name = t; f.updatedAt = now(); await saveFolder(f); render(); } }],
    ["Move…", async () => {
      const d = await pickDestination({ notebooks: false, exclude: descendants(f.id) });
      if (!d) return;
      f.parentId = d.folderId; f.updatedAt = now(); await saveFolder(f); render();
    }],
    ["Delete folder (keeps contents)", async () => {
      if (!confirm(`Delete folder "${f.name}"? Its contents move up one level.`)) return;
      for (const c of state.folders) if (c.parentId === f.id) { c.parentId = f.parentId; c.updatedAt = now(); await saveFolder(c); }
      for (const b of state.notebooks) if (b.folderId === f.id) { b.folderId = f.parentId; b.updatedAt = now(); await saveNotebook(b); }
      for (const p of state.notes) if (p.folderId === f.id && p.notebookId === null) { p.folderId = f.parentId; await saveNote(p); }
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
    ["Rename", async () => { const t = prompt("Notebook name", b.name)?.trim(); if (t) { b.name = t; b.updatedAt = now(); await saveNotebook(b); render(); } }],
    ["Change color", async () => {
      const c = await choose("Cover color", NB_COLORS.map((v) => ({ label: v, value: v })));
      if (c) { b.color = c; b.updatedAt = now(); await saveNotebook(b); render(); }
    }],
    ["Move…", async () => {
      const d = await pickDestination({ notebooks: false });
      if (!d) return;
      b.folderId = d.folderId; b.updatedAt = now(); await saveNotebook(b); render();
    }],
    ["Delete notebook and its pages", async () => {
      const pages = pagesOf(b.id);
      if (!confirm(`Delete "${b.name}" and move its ${pages.length} pages to the trash?`)) return;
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
  const items: [string, () => void | Promise<void>][] = [
    ["✍️ Freeform page", () => newPage("ink")],
    ["📝 Text note", () => newPage("text")],
  ];
  if (s.kind !== "notebook") {
    items.push(["📓 Notebook", newNotebook], ["📁 Folder", newFolder]);
  }
  popMenu(x, y, items);
}

/* ---------- events ---------- */
let saveTimer: number | undefined;
root.addEventListener("input", (e) => {
  const t = e.target as HTMLElement;
  const n = active();
  if (t.id === "search") {
    state.query = (t as HTMLInputElement).value;
    render(["list"]);
  } else if (t.id === "body" && n) {
    n.body = (t as HTMLTextAreaElement).value;
    n.updatedAt = now();
    clearTimeout(saveTimer);
    saveTimer = window.setTimeout(() => saveNote(n), 300);
    render(["list", "side"]);
  } else if (t.id === "title" && n) {
    n.title = (t as HTMLInputElement).value;
    n.updatedAt = now();
    clearTimeout(saveTimer);
    saveTimer = window.setTimeout(() => saveNote(n), 300);
    render(["list"]);
  }
});

root.addEventListener("change", async (e) => {
  const t = e.target as HTMLInputElement;
  const n = active();
  if (t instanceof HTMLInputElement && t.type === "checkbox" && n && t.dataset.line) {
    await touchPage(n, { body: toggleTask(n.body, Number(t.dataset.line)) });
    render(["list", "body"]);
  }
});

function go(s: Scope) {
  state.scope = s;
  state.tag = null;
  state.query = "";
  state.activeId = null;
  render();
}

root.addEventListener("click", async (e) => {
  const target = e.target as HTMLElement;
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
  if (!el) return;
  const n = active();
  if (el.dataset.scope) go(JSON.parse(el.dataset.scope));
  else if (el.dataset.go) go(JSON.parse(el.dataset.go));
  else if (el.dataset.tag) {
    state.tag = state.tag === el.dataset.tag ? null : el.dataset.tag!;
    state.activeId = null;
    render();
  } else if (el.dataset.open) {
    state.activeId = el.dataset.open;
    state.preview = false;
    render(["list", "bar", "body"]);
  } else if (el.id === "new") {
    const r = el.getBoundingClientRect();
    openNew(r.left, r.bottom + 6);
  } else if (el.id === "empty-trash") {
    if (!confirm("Delete everything in the trash forever?")) return;
    for (const p of state.notes.filter((x) => x.deletedAt !== null)) await purgeNote(p.id);
    state.notes = state.notes.filter((x) => x.deletedAt === null);
    state.activeId = null;
    render();
  } else if (el.id === "back") {
    state.activeId = null;
    render(["list", "bar", "body"]);
  } else if (el.id === "focus") {
    state.focus = !state.focus;
    render(["bar"]);
    document.querySelector(".shell")!.classList.toggle("focus", state.focus);
    window.dispatchEvent(new Event("resize"));
  } else if (n && el.id === "move") await movePage(n);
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
  const el = (e.target as HTMLElement).closest<HTMLElement>("[data-open], [data-go]");
  if (el && (e.key === "Enter" || e.key === " ") && (e.target as HTMLElement) === el) { e.preventDefault(); el.click(); }
});

addEventListener("keydown", (e) => {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "n") {
    e.preventDefault();
    void newPage("text");
  }
});

(async () => {
  [state.notes, state.folders, state.notebooks] = await Promise.all([loadNotes(), loadFolders(), loadNotebooks()]);
  render();
  if ("serviceWorker" in navigator && location.protocol.startsWith("http")) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
})();
