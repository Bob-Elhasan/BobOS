// One dialog system for the whole app. Every sheet shares the same frame:
// a header with the title and a close button, a body that scrolls, an
// optional footer that stays put, the same open and close motion, and the
// same ways out (Escape, a tap on the backdrop, Android back). On phones
// sheets rise from the bottom edge.
import { icon } from "./icons";

const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);

/* ---------- the stack of open sheets ---------- */
interface Open { wrap: HTMLElement; close: () => void; dismissable: boolean }
const stack: Open[] = [];

addEventListener("keydown", (e) => {
  const top = stack[stack.length - 1];
  if (e.key !== "Escape" || !top) return;
  e.preventDefault();
  e.stopPropagation();
  if (top.dismissable) top.close();
}, true);

/** Close the top sheet (Android back). Returns false when none is open. */
export function closeTop(): boolean {
  const top = stack[stack.length - 1];
  if (!top) return false;
  if (top.dismissable) top.close();
  return true;
}
export const sheetOpen = () => stack.length > 0;

export interface Sheet {
  wrap: HTMLElement;
  el: HTMLElement;
  body: HTMLElement;
  foot: HTMLElement;
  close: () => void;
  /** Runs once when the sheet closes, however it closes. */
  onClose: (fn: () => void) => void;
  setTitle: (t: string) => void;
}

export interface SheetOpts {
  title: string;
  /** Extra class on the sheet for its size and layout: wide, setup, settings, stylus, ocr, small. */
  cls?: string;
  body?: string;
  foot?: string;
  /** Default true. A busy sheet sets false: no close button, no Escape. */
  dismissable?: boolean;
  /** A subtitle under the title. */
  sub?: string;
}

export function sheet(o: SheetOpts): Sheet {
  document.querySelectorAll(".ctx").forEach((m) => m.remove());
  const dismissable = o.dismissable ?? true;
  const wrap = document.createElement("div");
  wrap.className = "modal";
  wrap.innerHTML = `<div class="sheet ${o.cls ?? ""}" role="dialog" aria-modal="true" aria-label="${esc(o.title)}">
    <header class="sh-head"><div class="sh-t"><h3>${esc(o.title)}</h3>${o.sub ? `<p class="sub">${esc(o.sub)}</p>` : ""}</div>
      ${dismissable ? `<button type="button" class="icon-btn sh-x" data-close aria-label="Close" title="Close">${icon("close", 18)}</button>` : ""}</header>
    <div class="sh-body">${o.body ?? ""}</div>
    <footer class="sh-foot"${o.foot ? "" : " hidden"}>${o.foot ?? ""}</footer></div>`;
  document.body.appendChild(wrap);
  const el = wrap.firstElementChild as HTMLElement;
  const prevFocus = document.activeElement as HTMLElement | null;
  const hooks: (() => void)[] = [];
  let closed = false;
  const close = () => {
    if (closed) return;
    closed = true;
    const i = stack.findIndex((s) => s.wrap === wrap);
    if (i >= 0) stack.splice(i, 1);
    hooks.forEach((f) => f());
    wrap.classList.add("closing");
    wrap.style.pointerEvents = "none";
    setTimeout(() => wrap.remove(), 170);
    prevFocus?.focus?.({ preventScroll: true });
  };
  stack.push({ wrap, close, dismissable });
  wrap.addEventListener("pointerdown", (e) => { if (e.target === wrap && dismissable) close(); });
  wrap.addEventListener("click", (e) => { if ((e.target as HTMLElement).closest("[data-close]")) close(); });
  return {
    wrap, el,
    body: el.querySelector(".sh-body")!,
    foot: el.querySelector(".sh-foot")!,
    close,
    onClose: (fn) => hooks.push(fn),
    setTitle: (t) => { el.querySelector("h3")!.textContent = t; },
  };
}

/* ---------- prompt / confirm / alert ---------- */
interface Opts { ok?: string; cancel?: string; danger?: boolean; message?: string }

function open<T>(title: string, html: string, foot: string, onOk: (s: Sheet) => T, onCancel: T, focus?: string): Promise<T> {
  return new Promise((resolve) => {
    const s = sheet({ title, cls: "small", body: `<form novalidate>${html}<button type="submit" hidden></button></form>`, foot });
    s.wrap.classList.add("dialog");
    let result = onCancel;
    s.onClose(() => resolve(result));
    const form = s.body.querySelector("form")!;
    const ok = () => { result = onOk(s); s.close(); };
    form.addEventListener("submit", (e) => { e.preventDefault(); ok(); });
    s.foot.querySelector("[data-ok]")?.addEventListener("click", ok);
    requestAnimationFrame(() => {
      const el = s.el.querySelector<HTMLElement>(focus ?? "[data-ok]");
      el?.focus();
      if (el instanceof HTMLInputElement) el.select();
    });
  });
}

const buttons = (o: Opts, fallbackOk: string) =>
  `${o.cancel === "" ? "" : `<button type="button" data-close>${esc(o.cancel ?? "Cancel")}</button>`}<button type="button" data-ok class="${o.danger ? "danger-solid" : "primary"}">${esc(o.ok ?? fallbackOk)}</button>`;

/** Ask for a line of text. Resolves the trimmed text, or null when cancelled or left empty. */
export function askText(title: string, value = "", o: Opts & { placeholder?: string } = {}): Promise<string | null> {
  return open(
    title,
    `${o.message ? `<p class="hint">${esc(o.message)}</p>` : ""}
     <input type="text" dir="auto" value="${esc(value)}" placeholder="${esc(o.placeholder ?? "")}" autocomplete="off" enterkeyhint="done">`,
    buttons(o, value ? "Save" : "Create"),
    (s) => s.body.querySelector("input")!.value.trim() || null,
    null,
    "input",
  );
}

/** Ask yes or no. */
export function ask(title: string, o: Opts = {}): Promise<boolean> {
  return open(title, o.message ? `<p class="hint">${esc(o.message)}</p>` : "", buttons(o, "OK"), () => true, false);
}

/** Tell the user something. */
export function tell(title: string, message = ""): Promise<void> {
  return open(title, message ? `<p class="hint">${esc(message)}</p>` : "", buttons({ cancel: "" }, "OK"), () => undefined, undefined);
}

/* ---------- pickers ---------- */
export interface Choice<T> { label: string; value: T; indent?: number; hint?: string; icon?: string; on?: boolean }

/** Pick one from a list. */
export function choose<T>(title: string, options: Choice<T>[]): Promise<T | undefined> {
  return new Promise((resolve) => {
    const s = sheet({
      title,
      cls: "pick",
      body: `<div class="opts">${options
        .map((o, i) => `<button data-i="${i}" class="${o.on ? "on" : ""}" style="padding-inline-start:${12 + (o.indent ?? 0) * 18}px">${o.icon ? icon(o.icon) : ""}<span dir="auto">${esc(o.label)}</span>${o.hint ? `<em>${esc(o.hint)}</em>` : ""}${o.on ? icon("check", 16) : ""}</button>`)
        .join("")}</div>`,
    });
    let v: T | undefined;
    s.onClose(() => resolve(v));
    s.body.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest<HTMLElement>("[data-i]");
      if (b) { v = options[+b.dataset.i!].value; s.close(); }
    });
  });
}

/** Pick from a grid of visual tiles: tile(value) returns the tile's inner HTML. */
export function chooseTiles<T>(title: string, options: Choice<T>[], tile: (v: T) => string, cls = ""): Promise<T | undefined> {
  return new Promise((resolve) => {
    const s = sheet({
      title,
      cls: "pick",
      body: `<div class="tiles ${cls}">${options
        .map((o, i) => `<button data-i="${i}" class="tile${o.on ? " on" : ""}" title="${esc(o.label)}">${tile(o.value)}<span>${esc(o.label)}</span></button>`)
        .join("")}</div>`,
    });
    let v: T | undefined;
    s.onClose(() => resolve(v));
    s.body.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest<HTMLElement>("[data-i]");
      if (b) { v = options[+b.dataset.i!].value; s.close(); }
    });
  });
}

/** A progress sheet while work runs. Errors show as a message and resolve undefined. */
export async function busy<T>(title: string, work: (say: (m: string) => void) => Promise<T>): Promise<T | undefined> {
  const s = sheet({ title, cls: "small busy", dismissable: false, body: `<div class="busy-row"><span class="spin"></span><p class="status">Working…</p></div>` });
  const status = s.body.querySelector(".status")!;
  try {
    return await work((m) => (status.textContent = m));
  } catch (e) {
    s.close();
    void tell(`${title} failed`, (e as Error).message);
    return undefined;
  } finally {
    s.close();
  }
}
