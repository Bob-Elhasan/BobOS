// One place where "the pencil did something that is not a stroke" arrives:
// native stylus key and button events from the Android shell (PenPlugin in
// MainActivity), plus keyboard keys that are not typing (F-keys, media keys,
// a presenter clicker). Each event becomes a signal string such as
// "key:308" or "btn:32" that a learned binding can match.

import { registerPlugin, type PluginListenerHandle } from "@capacitor/core";
import { isNative } from "./native";
import { isTypingKey, normalizeStylus } from "./ink/stylus";

export interface NativePenEvent {
  kind: "key" | "button" | "tool";
  action: "down" | "up";
  code?: number;
  name?: string;
  repeat?: number;
  buttons?: number;
  actionButton?: number;
  tool?: number;
  stylus?: boolean;
  device?: string;
}

export interface PenSignal {
  /** Stable id to bind against, e.g. "key:308". */
  signal: string;
  /** Human readable, e.g. "KEYCODE_STYLUS_BUTTON_PRIMARY". */
  label: string;
  down: boolean;
  /** True when this could be a pencil gesture (not ordinary typing). */
  learnable: boolean;
  raw: NativePenEvent | KeyboardEvent;
}

interface PenPlugin {
  setCapture(o: { codes: number[] }): Promise<void>;
  addListener(event: "penEvent", cb: (e: NativePenEvent) => void): Promise<PluginListenerHandle>;
}

const Pen = registerPlugin<PenPlugin>("Pen");
const listeners = new Set<(s: PenSignal) => void>();
let started = false;

function emit(s: PenSignal) { for (const l of listeners) l(s); }

function fromNative(e: NativePenEvent): PenSignal {
  if (e.kind === "key") {
    const code = e.code ?? 0;
    return { signal: `key:${code}`, label: e.name || `Key ${code}`, down: e.action === "down", learnable: !isTypingKey(code) && (e.repeat ?? 0) === 0, raw: e };
  }
  if (e.kind === "button") {
    const b = e.actionButton || e.buttons || 0;
    return { signal: `btn:${b}`, label: `Pen button ${b}`, down: e.action === "down", learnable: true, raw: e };
  }
  return { signal: `tool:${e.tool}`, label: `Tool type ${e.tool}`, down: e.action === "down", learnable: false, raw: e };
}

function fromKey(e: KeyboardEvent, down: boolean): PenSignal | null {
  const t = e.target as HTMLElement | null;
  if (t && /INPUT|TEXTAREA|SELECT/.test(t.tagName)) return null;
  // Function keys, media keys and the like; never letters, digits or editing keys.
  const learnable = !e.ctrlKey && !e.metaKey && !e.altKey && e.key.length > 1 &&
    !/^(Shift|Control|Alt|Meta|CapsLock|Tab|Enter|Backspace|Delete|Escape|Arrow|Home|End|Page|Insert|Dead|Unidentified)/.test(e.key);
  return { signal: `kbd:${e.code || e.key}`, label: e.key, down, learnable: learnable && !e.repeat, raw: e };
}

/** Keys the native shell should swallow (so the WebView never sees them). */
export async function syncCapture(): Promise<void> {
  if (!isNative()) return;
  let codes: number[] = [];
  try {
    const raw = JSON.parse(localStorage.getItem("bobbywriter-ink") ?? "{}");
    codes = normalizeStylus(raw.stylus).bindings
      .filter((b) => b.signal.startsWith("key:") && b.cmd !== "none")
      .map((b) => Number(b.signal.slice(4)));
  } catch { /* corrupt prefs: capture nothing */ }
  await Pen.setCapture({ codes }).catch(() => {});
}

function start() {
  if (started) return;
  started = true;
  addEventListener("keydown", (e) => { const s = fromKey(e, true); if (s) emit(s); });
  addEventListener("keyup", (e) => { const s = fromKey(e, false); if (s) emit(s); });
  if (isNative()) {
    void Pen.addListener("penEvent", (e) => emit(fromNative(e))).catch(() => {});
    void syncCapture();
    addEventListener("bw-prefs", () => void syncCapture());
  }
}

/** Listen to pencil signals. Returns an unsubscribe function. */
export function onPenSignal(fn: (s: PenSignal) => void): () => void {
  start();
  listeners.add(fn);
  return () => listeners.delete(fn);
}

/** Resolve with the next learnable signal (a pencil gesture), or null after the timeout. */
export function learnNext(ms = 12000): { done: Promise<PenSignal | null>; cancel: () => void } {
  let off = () => {};
  let timer = 0;
  let finish: (s: PenSignal | null) => void = () => {};
  const done = new Promise<PenSignal | null>((resolve) => {
    finish = (s) => { off(); clearTimeout(timer); resolve(s); };
    off = onPenSignal((s) => { if (s.down && s.learnable) finish(s); });
    timer = window.setTimeout(() => finish(null), ms);
  });
  return { done, cancel: () => finish(null) };
}

export const nativePenAvailable = isNative;
