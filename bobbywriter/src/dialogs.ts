// One dialog system for the whole app. Every sheet shares the same frame:
// a header with the title and a close button, a body that scrolls, an
// optional footer that stays put, the same open and close motion, and the
// same ways out (Escape, a tap on the backdrop, Android back). On phones
// sheets rise from the bottom edge.
import { icon } from "./icons";
import { Tracker, project, reducedMotion, rubberband, spring } from "./motion";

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

/**
 * Phones: pull a sheet down by its header to dismiss it. It follows the finger
 * 1:1, resists when pulled up, and on release a flick is projected forward: if it
 * would land past a third of the sheet it closes at the finger's speed,
 * otherwise it springs back. It can be grabbed again mid-flight.
 */
function dragToDismiss(wrap: HTMLElement, el: HTMLElement, close: () => void): () => void {
  const ac = new AbortController();
  const sig = { signal: ac.signal };
  const head = el.querySelector<HTMLElement>(".sh-head")!;
  let y = 0, start = 0, base = 0, id = -1, live = false, stop: (() => void) | null = null;
  const tr = new Tracker();
  const phone = () => matchMedia("(max-width: 600px)").matches;
  const set = (v: number) => {
    y = v;
    el.style.transform = v ? `translateY(${v}px)` : "";
    wrap.style.setProperty("--scrim-k", String(Math.max(0, 1 - v / (el.offsetHeight || 1))));
  };
  el.addEventListener("pointerdown", (e) => {
    if (!phone() || e.button > 0 || !(e.target as HTMLElement).closest(".sh-head") && e.clientY - el.getBoundingClientRect().top > 24) return;
    if ((e.target as HTMLElement).closest("button, input, select, textarea")) return;
    stop?.(); stop = null;                       // grab it mid-flight, from where it is now
    id = e.pointerId; start = e.clientY; base = y; live = false;
    tr.reset(); tr.add(e.clientY);
  });
  addEventListener("pointermove", (e) => {
    if (e.pointerId !== id) return;
    const d = e.clientY - start;
    if (!live && Math.abs(d) < 8) return;        // a little hysteresis before it counts as a drag
    if (!live) { live = true; head.setPointerCapture?.(e.pointerId); el.style.animation = "none"; el.classList.add("dragging"); }
    tr.add(e.clientY);
    const raw = base + d;
    set(raw < 0 ? rubberband(raw, el.offsetHeight) : raw);
  }, sig);
  const end = (e: PointerEvent) => {
    if (e.pointerId !== id) return;
    id = -1;
    if (!live) return;
    live = false;
    el.classList.remove("dragging");
    tr.add(e.clientY); // a pause before letting go means no flick
    const v = tr.velocity();
    const h = el.offsetHeight;
    const lands = y + project(v);
    if (lands > h / 3 && v > -200) {
      wrap.classList.add("dragged");
      if (reducedMotion()) return close();
      stop = spring(y, h + 20, Math.max(v, 600), { response: 0.3, damping: 1 }, set, () => {});
      close();
    } else {
      stop = reducedMotion() ? (set(0), null) : spring(y, 0, v, { response: 0.32, damping: 0.86 }, set, () => { stop = null; });
    }
  };
  addEventListener("pointerup", end, sig);
  addEventListener("pointercancel", end, sig);
  return () => ac.abort();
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
  // Backdrop: dismiss on release, and only if the press also started there.
  let downOnBackdrop = false;
  wrap.addEventListener("pointerdown", (e) => { downOnBackdrop = e.target === wrap; });
  wrap.addEventListener("pointerup", (e) => { if (downOnBackdrop && e.target === wrap && dismissable) close(); downOnBackdrop = false; });
  if (dismissable) hooks.push(dragToDismiss(wrap, el, close));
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

/** A short, non-blocking confirmation that fades away on its own (like an iOS HUD banner). */
export function toast(text: string, ms = 2200) {
  document.querySelector(".toast")?.remove();
  const t = document.createElement("div");
  t.className = "toast";
  t.setAttribute("role", "status");
  t.textContent = text;
  document.body.append(t);
  setTimeout(() => { t.classList.add("out"); setTimeout(() => t.remove(), 260); }, ms);
}
