import "@fontsource/permanent-marker/latin-400.css";
import "./styles.css";
import { loadFolders, loadNotes, purgeNote, saveFolder, saveNote, uid } from "./db";
import { extractTags, renderMarkdown, titleOf, toggleTask } from "./markdown";
import type { Folder, Note } from "./types";

type Scope = { kind: "all" } | { kind: "unfiled" } | { kind: "trash" } | { kind: "folder"; id: string };

const state = {
  notes: [] as Note[],
  folders: [] as Folder[],
  scope: { kind: "all" } as Scope,
  tag: null as string | null,
  query: "",
  activeId: null as string | null,
  preview: false,
};

const root = document.getElementById("app")!;
const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

const live = () => state.notes.filter((n) => n.deletedAt === null);
const liveFolders = () => state.folders.filter((f) => f.deletedAt === null);
const active = () => state.notes.find((n) => n.id === state.activeId) ?? null;

function visibleNotes(): Note[] {
  const q = state.query.trim().toLowerCase();
  const { scope } = state;
  return state.notes
    .filter((n) => (scope.kind === "trash" ? n.deletedAt !== null : n.deletedAt === null))
    .filter((n) => scope.kind !== "unfiled" || n.folderId === null)
    .filter((n) => scope.kind !== "folder" || n.folderId === scope.id)
    .filter((n) => !state.tag || extractTags(n.body).includes(state.tag))
    .filter((n) => !q || n.body.toLowerCase().includes(q))
    .sort((a, b) => Number(b.pinned) - Number(a.pinned) || b.updatedAt - a.updatedAt);
}

function allTags(): [string, number][] {
  const counts = new Map<string, number>();
  for (const n of live()) for (const t of extractTags(n.body)) counts.set(t, (counts.get(t) ?? 0) + 1);
  return [...counts].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
}

const isScope = (s: Scope) => JSON.stringify(s) === JSON.stringify(state.scope);

function sidebarHtml(): string {
  const item = (label: string, s: Scope, count: number, icon: string) =>
    `<button class="nav${isScope(s) && !state.tag ? " on" : ""}" data-scope='${esc(JSON.stringify(s))}'><span>${icon} ${esc(label)}</span><em>${count}</em></button>`;
  const folders = liveFolders()
    .sort((a, b) => a.name.localeCompare(b.name))
    .map((f) => item(f.name, { kind: "folder", id: f.id }, live().filter((n) => n.folderId === f.id).length, "▤"))
    .join("");
  const tags = allTags()
    .map(([t, c]) => `<button class="chip${state.tag === t ? " on" : ""}" data-tag="${esc(t)}">#${esc(t)} <em>${c}</em></button>`)
    .join("");
  return `
    <div class="brand"><img src="./icon-64.png" alt="" width="28" height="28"> BobbyWriter</div>
    ${item("All notes", { kind: "all" }, live().length, "◉")}
    ${item("Unfiled", { kind: "unfiled" }, live().filter((n) => n.folderId === null).length, "○")}
    <div class="label">Folders <button class="ghost" id="add-folder" title="New folder">+</button></div>
    ${folders || '<div class="empty-s">No folders yet</div>'}
    <div class="label">Tags</div>
    <div class="chips">${tags || '<div class="empty-s">Type #tag inside a note</div>'}</div>
    ${item("Trash", { kind: "trash" }, state.notes.filter((n) => n.deletedAt !== null).length, "⌫")}`;
}

function listHtml(): string {
  const items = visibleNotes()
    .map((n) => {
      const body = n.body.split("\n").slice(1).join(" ").replace(/\s+/g, " ").trim().slice(0, 90);
      return `<button class="card${n.id === state.activeId ? " on" : ""}" data-id="${n.id}">
        <strong dir="auto">${n.pinned ? "📌 " : ""}${esc(titleOf(n.body) || "Empty note")}</strong>
        <span dir="auto">${esc(body)}</span>
        <time>${new Date(n.updatedAt).toLocaleDateString()}</time></button>`;
    })
    .join("");
  return `
    <div class="bar">
      <input id="search" type="search" dir="auto" placeholder="Search" value="${esc(state.query)}" />
      <button class="primary" id="new-note" title="New note (Ctrl+N)">+ New</button>
    </div>
    <div class="cards">${items || '<div class="empty">Nothing here yet</div>'}</div>`;
}

function editorHtml(): string {
  const n = active();
  if (!n) return '<div class="empty big">Pick a note or create one</div>';
  const trashed = n.deletedAt !== null;
  const folderOpts = [`<option value="">Unfiled</option>`]
    .concat(liveFolders().map((f) => `<option value="${f.id}"${f.id === n.folderId ? " selected" : ""}>${esc(f.name)}</option>`))
    .join("");
  return `
    <div class="bar">
      <button class="back" id="back" title="Back">‹</button>
      <select id="folder-pick" ${trashed ? "disabled" : ""}>${folderOpts}</select>
      <span class="grow"></span>
      ${
        trashed
          ? '<button id="restore">Restore</button><button class="danger" id="purge">Delete forever</button>'
          : `<button id="pin" class="${n.pinned ? "on" : ""}">Pin</button>
             <button id="mode">${state.preview ? "Edit" : "Preview"}</button>
             <button class="danger" id="trash">Trash</button>`
      }
    </div>
    ${
      state.preview || trashed
        ? `<article class="md" id="md">${renderMarkdown(n.body)}</article>`
        : `<textarea id="body" dir="auto" spellcheck="true" placeholder="Start writing. Use # for headings, - [ ] for checklists, #tag for tags.">${esc(n.body)}</textarea>`
    }`;
}

function render(parts: ("side" | "list" | "editor")[] = ["side", "list", "editor"]) {
  if (!root.firstElementChild) {
    root.innerHTML = '<div class="shell"><aside id="side"></aside><section id="list"></section><main id="editor"></main></div>';
  }
  const shell = root.firstElementChild as HTMLElement;
  shell.classList.toggle("has-note", !!state.activeId);
  if (parts.includes("side")) document.getElementById("side")!.innerHTML = sidebarHtml();
  if (parts.includes("list")) {
    const searching = document.activeElement?.id === "search";
    document.getElementById("list")!.innerHTML = listHtml();
    if (searching) {
      const s = document.getElementById("search") as HTMLInputElement;
      s.focus();
      s.setSelectionRange(s.value.length, s.value.length);
    }
  }
  if (parts.includes("editor")) document.getElementById("editor")!.innerHTML = editorHtml();
}

async function touch(n: Note, patch: Partial<Note>) {
  Object.assign(n, patch, { updatedAt: Date.now() });
  await saveNote(n);
}

async function newNote() {
  const now = Date.now();
  const folderId = state.scope.kind === "folder" ? state.scope.id : null;
  const n: Note = { id: uid(), body: "", folderId, pinned: false, createdAt: now, updatedAt: now, deletedAt: null };
  state.notes.push(n);
  if (state.scope.kind === "trash") state.scope = { kind: "all" };
  state.activeId = n.id;
  state.preview = false;
  await saveNote(n);
  render();
  (document.getElementById("body") as HTMLTextAreaElement | null)?.focus();
}

let saveTimer: number | undefined;
root.addEventListener("input", (e) => {
  const t = e.target as HTMLElement;
  if (t.id === "search") {
    state.query = (t as HTMLInputElement).value;
    render(["list"]);
  } else if (t.id === "body") {
    const n = active();
    if (!n) return;
    n.body = (t as HTMLTextAreaElement).value;
    n.updatedAt = Date.now();
    clearTimeout(saveTimer);
    saveTimer = window.setTimeout(() => saveNote(n), 300);
    render(["list", "side"]);
  }
});

root.addEventListener("change", async (e) => {
  const t = e.target as HTMLInputElement | HTMLSelectElement;
  const n = active();
  if (t.id === "folder-pick" && n) {
    await touch(n, { folderId: t.value || null });
    render(["side", "list"]);
  } else if (t instanceof HTMLInputElement && t.type === "checkbox" && n && t.dataset.line) {
    await touch(n, { body: toggleTask(n.body, Number(t.dataset.line)) });
    render(["list", "editor"]);
  }
});

root.addEventListener("click", async (e) => {
  const el = (e.target as HTMLElement).closest<HTMLElement>("button");
  if (!el) return;
  const n = active();
  if (el.dataset.scope) {
    state.scope = JSON.parse(el.dataset.scope);
    state.tag = null;
    state.activeId = null;
    render();
  } else if (el.dataset.tag) {
    state.tag = state.tag === el.dataset.tag ? null : el.dataset.tag!;
    state.activeId = null;
    render();
  } else if (el.dataset.id) {
    state.activeId = el.dataset.id;
    state.preview = false;
    render(["list", "editor"]);
  } else if (el.id === "new-note") await newNote();
  else if (el.id === "back") {
    state.activeId = null;
    render(["list", "editor"]);
  } else if (el.id === "add-folder") {
    const name = prompt("Folder name")?.trim();
    if (!name) return;
    const f: Folder = { id: uid(), name, updatedAt: Date.now(), deletedAt: null };
    state.folders.push(f);
    await saveFolder(f);
    render(["side"]);
  } else if (n && el.id === "mode") {
    state.preview = !state.preview;
    render(["editor"]);
  } else if (n && el.id === "pin") {
    await touch(n, { pinned: !n.pinned });
    render(["list", "editor"]);
  } else if (n && el.id === "trash") {
    await touch(n, { deletedAt: Date.now() });
    state.activeId = null;
    render();
  } else if (n && el.id === "restore") {
    await touch(n, { deletedAt: null });
    state.activeId = null;
    render();
  } else if (n && el.id === "purge") {
    if (!confirm("Delete this note forever?")) return;
    state.notes = state.notes.filter((x) => x.id !== n.id);
    await purgeNote(n.id);
    state.activeId = null;
    render();
  }
});

addEventListener("keydown", (e) => {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "n") {
    e.preventDefault();
    void newNote();
  }
});

(async () => {
  [state.notes, state.folders] = await Promise.all([loadNotes(), loadFolders()]);
  render();
  if ("serviceWorker" in navigator && location.protocol.startsWith("http")) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
})();
