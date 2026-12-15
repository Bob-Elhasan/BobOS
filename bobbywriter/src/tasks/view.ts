// HTML for the Tasks views: the quick-add box, grouped rows and the task sheet.
// Pure functions over task data; main.ts wires the events.

import { icon } from "../icons";
import { BUCKET_LABEL, bucketOf, byDue, dueLabel, timeLabel, type Bucket, type Quick, type Task } from "./parse";

export type TaskView = "today" | "upcoming" | "all" | "done";
export const VIEWS: [TaskView, string][] = [["today", "Today"], ["upcoming", "Upcoming"], ["all", "All"], ["done", "Done"]];
export type ListedTask = Task & { noteTitle: string };

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
export const taskKey = (t: Pick<Task, "noteId" | "line">) => `${t.noteId}:${t.line}`;
const PRIO_NAME = ["None", "Low", "Medium", "High"];

/** Title text with #tags highlighted (and nothing else interpreted). */
const titleHtml = (s: string) => esc(s).replace(/(^|\s)#([\p{L}\p{N}_-]+)/gu, '$1<span class="tag">#$2</span>');

export function metaHtml(t: Pick<Task, "due" | "time" | "repeat" | "prio" | "done">, today: string): string {
  const out: string[] = [];
  if (t.due) {
    const late = !t.done && t.due < today;
    out.push(`<span class="tchip${late ? " late" : t.due === today ? " today" : ""}">${icon("calendar", 13)}${dueLabel(t.due, today)}${t.time ? ` ${timeLabel(t.time)}` : ""}</span>`);
  }
  if (t.repeat) out.push(`<span class="tchip">${icon("repeat", 13)}${t.repeat}</span>`);
  if (t.prio) out.push(`<span class="tchip pr${t.prio}">${icon("flag", 13)}${PRIO_NAME[t.prio]}</span>`);
  return out.join("");
}

export function rowHtml(t: ListedTask, today: string, showNote = true): string {
  const k = taskKey(t);
  return `<div class="trow p${t.prio}${t.done ? " done" : ""}" data-task="${k}" role="button" tabindex="0">
    <button class="tcheck" data-tcheck="${k}" role="checkbox" aria-checked="${t.done}" aria-label="${t.done ? "Mark not done" : "Complete"}">${icon("check", 14)}</button>
    <div class="tmain"><span class="ttitle" dir="auto">${titleHtml(t.title) || "<i>Untitled task</i>"}</span>
      <span class="tmeta">${metaHtml(t, today)}${showNote ? `<span class="tnote" dir="auto">${icon("note", 12)}${esc(t.noteTitle)}</span>` : ""}</span></div>
  </div>`;
}

/** Group and order tasks for a view. */
export function grouped(all: ListedTask[], view: TaskView, today: string): [Bucket, ListedTask[]][] {
  const pick = (t: ListedTask) => {
    const b = bucketOf(t, today);
    if (view === "done") return b === "done";
    if (b === "done") return false;
    if (view === "today") return b === "overdue" || b === "today";
    if (view === "upcoming") return b !== "nodate";
    return true;
  };
  const order: Bucket[] = ["overdue", "today", "tomorrow", "week", "later", "nodate", "done"];
  const map = new Map<Bucket, ListedTask[]>();
  for (const t of all.filter(pick).sort(byDue)) {
    const b = bucketOf(t, today);
    (map.get(b) ?? map.set(b, []).get(b)!).push(t);
  }
  return order.filter((b) => map.has(b)).map((b) => [b, map.get(b)!]);
}

export function listHtml(all: ListedTask[], view: TaskView, today: string, quick: Quick | null): string {
  const groups = grouped(all, view, today);
  const counts = { today: grouped(all, "today", today).reduce((n, [, l]) => n + l.length, 0) };
  const body = groups.length
    ? groups.map(([b, l]) => `<div class="tgroup" data-bucket="${b}"><h5>${BUCKET_LABEL[b]}<em>${l.length}</em></h5>${l.map((t) => rowHtml(t, today)).join("")}</div>`).join("")
    : `<div class="empty tempty">${icon("tasks", 34)}<b>${view === "done" ? "Nothing completed yet" : view === "today" ? "All clear for today" : "No tasks"}</b><span>${view === "done" ? "Checked-off tasks show up here." : "Type a task above, like <i>Send brief tomorrow 3pm !!</i>, or add <code>- [ ]</code> lines to any text note."}</span></div>`;
  return `
    <div class="tviews seg" role="tablist">${VIEWS.map(([v, l]) => `<button role="tab" aria-selected="${v === view}" class="${v === view ? "on" : ""}" data-tview="${v}">${l}${v === "today" && counts.today ? ` <em>${counts.today}</em>` : ""}</button>`).join("")}</div>
    ${view === "done" ? "" : `<form class="qadd" autocomplete="off"><span class="qplus">${icon("plus", 16)}</span>
      <input id="qadd" dir="auto" enterkeyhint="done" placeholder="Add a task: Send brief tomorrow 3pm !!" aria-label="Add a task">
      <div class="qchips" id="qchips">${quick ? quickChips(quick, today) : ""}</div></form>`}
    <div class="tlist">${body}</div>`;
}

/** What the quick-add box understood so far, shown as you type. */
export function quickChips(q: Quick, today: string): string {
  if (!q.found.length) return "";
  return metaHtml({ ...q, done: false }, today);
}

export function sheetHtml(t: ListedTask, today: string): string {
  const d = (n: number) => { const x = new Date(); x.setDate(x.getDate() + n); return x; };
  const iso = (x: Date) => `${x.getFullYear()}-${String(x.getMonth() + 1).padStart(2, "0")}-${String(x.getDate()).padStart(2, "0")}`;
  const nextMon = d(((8 - new Date().getDay()) % 7) || 7);
  const quick: [string, string][] = [["Today", today], ["Tomorrow", iso(d(1))], ["Next Mon", iso(nextMon)], ["No date", ""]];
  return `
    <label class="tfield"><span class="sr">Task</span><input name="title" dir="auto" value="${esc(t.title)}" placeholder="Task"></label>
    <div class="tsec"><h4>${icon("calendar", 15)} Date</h4>
      <div class="seg tdates">${quick.map(([l, v]) => `<button type="button" data-due="${v}" class="${(t.due ?? "") === v ? "on" : ""}">${l}</button>`).join("")}</div>
      <div class="trow2"><input type="date" name="due" value="${t.due ?? ""}"><input type="time" name="time" value="${t.time ?? ""}" ${t.due ? "" : "disabled"}><button type="button" class="ghost" data-notime ${t.time ? "" : "hidden"}>No time</button></div></div>
    <div class="tsec"><h4>${icon("flag", 15)} Priority</h4>
      <div class="seg tprio">${[3, 2, 1, 0].map((p) => `<button type="button" data-prio="${p}" class="pr${p}${t.prio === p ? " on" : ""}">${icon("flag", 15)}${PRIO_NAME[p]}</button>`).join("")}</div></div>
    <div class="tsec"><h4>${icon("repeat", 15)} Repeat</h4>
      <select name="repeat"><option value="">Never</option>${["daily", "weekdays", "weekly", "monthly", "yearly"].map((r) => `<option value="${r}"${t.repeat === r ? " selected" : ""}>${r[0].toUpperCase() + r.slice(1)}</option>`).join("")}</select></div>
    <p class="hint">In <b>${esc(t.noteTitle)}</b>${t.due ? ` · reminder ${t.time ? `at ${timeLabel(t.time)}` : "in the morning"}` : ""}</p>`;
}
