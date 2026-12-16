// Stylus behaviour that does not touch the DOM: gesture settings, the
// commands a pencil gesture can run, scratch-out detection and splitting ink
// into lines for handwriting recognition.

import type { Stroke } from "./brushes";

export interface Pt { x: number; y: number }

/** Something a learned pencil gesture (double-tap, squeeze, a key) can do. */
export type PenCommand =
  | "none" | "toggleEraser" | "prevTool" | "lasso" | "highlighter" | "undo" | "redo" | "ring" | "nextFav" | "hand" | "laser"
  | "pen" | "shapes" | "text" | "sticky" | "colorSwap" | "ruler" | "zoomBox" | "toolbar" | "fullscreen" | "sizeUp" | "sizeDown";

export const COMMANDS: [PenCommand, string][] = [
  ["toggleEraser", "Switch pen and eraser"],
  ["prevTool", "Previous tool"],
  ["ring", "Quick tools ring"],
  ["lasso", "Lasso"],
  ["highlighter", "Highlighter on or off"],
  ["undo", "Undo"],
  ["redo", "Redo"],
  ["nextFav", "Next favorite pen"],
  ["hand", "Pan tool"],
  ["laser", "Laser pointer"],
  ["pen", "Pen"],
  ["shapes", "Shapes"],
  ["text", "Text"],
  ["sticky", "Sticky note"],
  ["colorSwap", "Swap to the last color"],
  ["sizeUp", "Thicker pen"],
  ["sizeDown", "Thinner pen"],
  ["ruler", "Ruler on or off"],
  ["zoomBox", "Zoom box on or off"],
  ["toolbar", "Hide or show the toolbar"],
  ["fullscreen", "Full screen on or off"],
  ["none", "Do nothing"],
];

/** A tool that is active only while a finger or a pen button is held. */
export type HoldTool = "none" | "eraser" | "lasso" | "highlighter" | "line" | "hand" | "laser";
export const HOLD_TOOLS: [HoldTool, string][] = [
  ["eraser", "Eraser"],
  ["lasso", "Lasso (select)"],
  ["highlighter", "Highlighter"],
  ["line", "Straight lines"],
  ["hand", "Scroll the page"],
  ["laser", "Laser pointer"],
  ["none", "Nothing"],
];

export interface PenBinding { signal: string; label: string; cmd: PenCommand }

export interface StylusPrefs {
  /** Hold the pen still on the page to open the quick tools ring. */
  holdRing: boolean;
  /** Scribble over ink to delete it. */
  scratchOut: boolean;
  /** Once a pen has been used, a single finger pans instead of drawing. */
  penOnly: boolean;
  /** Tool while a finger rests on the screen away from the pen. */
  fingerHold: HoldTool;
  /** Tool while the pen's side button is held. */
  penButton: HoldTool;
  /** Learned pencil gestures and keys. */
  bindings: PenBinding[];
  /** Click the side button while the pen hovers (without touching). */
  buttonTap: PenCommand;
}

export const DEFAULT_STYLUS: StylusPrefs = {
  holdRing: true, scratchOut: true, penOnly: true, fingerHold: "none", penButton: "eraser", bindings: [], buttonTap: "none",
};

/** Fill in fields added after the prefs were first saved. */
export const normalizeStylus = (s?: Partial<StylusPrefs>): StylusPrefs => ({ ...DEFAULT_STYLUS, ...s, bindings: s?.bindings ?? [] });

/* ---------------- scratch-out ---------------- */

/**
 * A fast back-and-forth scribble: at least four reversals along its main
 * axis and a path much longer than its size. Ordinary shading has longer
 * strokes in one direction and rarely reaches four reversals quickly.
 */
export function isScratch(pts: Pt[]): boolean {
  if (pts.length < 10) return false;
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity, len = 0;
  pts.forEach((p, i) => {
    x0 = Math.min(x0, p.x); y0 = Math.min(y0, p.y); x1 = Math.max(x1, p.x); y1 = Math.max(y1, p.y);
    if (i) len += Math.hypot(p.x - pts[i - 1].x, p.y - pts[i - 1].y);
  });
  const w = x1 - x0, h = y1 - y0, diag = Math.hypot(w, h);
  if (diag < 18 || len < diag * 3) return false;
  const horiz = w >= h;
  const span = horiz ? w : h;
  const tol = Math.max(6, span * 0.2);
  let dir = 0, rev = 0;
  let ext = horiz ? pts[0].x : pts[0].y;
  for (const p of pts) {
    const c = horiz ? p.x : p.y;
    if (dir >= 0 && c < ext - tol) { if (dir > 0) rev++; dir = -1; ext = c; }
    else if (dir <= 0 && c > ext + tol) { if (dir < 0) rev++; dir = 1; ext = c; }
    else if ((dir > 0 && c > ext) || (dir < 0 && c < ext)) ext = c;
  }
  return rev >= 4;
}

interface Box { x0: number; y0: number; x1: number; y1: number }
function boxOf(pts: number[]): Box {
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (let i = 0; i < pts.length; i += 3) {
    x0 = Math.min(x0, pts[i]); x1 = Math.max(x1, pts[i]);
    y0 = Math.min(y0, pts[i + 1]); y1 = Math.max(y1, pts[i + 1]);
  }
  return { x0, y0, x1, y1 };
}

/** Ids of strokes the scribble covers: most of their points fall inside its box. */
export function scratchedIds(scratch: Pt[], strokes: Stroke[], pad = 4): string[] {
  const xs = scratch.map((p) => p.x), ys = scratch.map((p) => p.y);
  const b = { x0: Math.min(...xs) - pad, y0: Math.min(...ys) - pad, x1: Math.max(...xs) + pad, y1: Math.max(...ys) + pad };
  const out: string[] = [];
  for (const s of strokes) {
    const n = s.pts.length / 3;
    if (!n) continue;
    let inside = 0;
    for (let i = 0; i < s.pts.length; i += 3) {
      const x = s.pts[i], y = s.pts[i + 1];
      if (x >= b.x0 && x <= b.x1 && y >= b.y0 && y <= b.y1) inside++;
    }
    if (inside / n >= 0.6) out.push(s.id);
  }
  return out;
}

/* ---------------- lines for recognition ---------------- */

/**
 * Group strokes into lines of writing, top to bottom. A stroke joins a line
 * when its vertical middle falls inside the line's band. Strokes keep their
 * drawing order inside a line, which is what recognizers expect (and keeps
 * right-to-left Arabic right).
 */
export function splitLines(strokes: Stroke[]): Stroke[][] {
  const items = strokes.filter((s) => s.pts.length >= 3).map((s) => ({ s, b: boxOf(s.pts) }));
  if (!items.length) return [];
  const heights = items.map((i) => i.b.y1 - i.b.y0).sort((a, b) => a - b);
  const typical = Math.max(heights[Math.floor(heights.length / 2)], 8);
  const lines: { y0: number; y1: number; items: typeof items }[] = [];
  for (const it of [...items].sort((a, b) => (a.b.y0 + a.b.y1) - (b.b.y0 + b.b.y1))) {
    const mid = (it.b.y0 + it.b.y1) / 2;
    const line = lines.find((l) => mid >= l.y0 - typical * 0.25 && mid <= l.y1 + typical * 0.25);
    // Tall strokes (a long descender, an underline) must not glue two lines together.
    const h = Math.min(it.b.y1 - it.b.y0, typical * 1.5);
    if (line) { line.items.push(it); line.y0 = Math.min(line.y0, mid - h / 2); line.y1 = Math.max(line.y1, mid + h / 2); }
    else lines.push({ y0: mid - h / 2, y1: mid + h / 2, items: [it] });
  }
  const order = new Map(strokes.map((s, i) => [s.id, i]));
  return lines
    .sort((a, b) => a.y0 - b.y0)
    .map((l) => l.items.map((i) => i.s).sort((a, b) => (order.get(a.id) ?? 0) - (order.get(b.id) ?? 0)));
}

/* ---------------- signals ---------------- */

/** Android key codes that are ordinary typing; these can never be learned as pencil gestures. */
export function isTypingKey(code: number): boolean {
  return (code >= 7 && code <= 18) || (code >= 29 && code <= 77) || (code >= 81 && code <= 81) || code === 111 || code === 112 || code === 61 || code === 62 || code === 66 || code === 67;
}
