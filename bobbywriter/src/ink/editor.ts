import { BRUSHES, brushDef, drawStroke, type BrushId, type Stroke } from "./brushes";
import { GRID, PAPERS, renderToCanvas, strokeBox, type InkDoc } from "./doc";
import {
  boxesOverlap, circleHitsStroke, isClosedLoop, shareInside, straightness, unionBox, bboxOf,
  type Box, type Pt,
} from "./geometry";
import { buildToolbar, type Toolbar } from "./toolbar";
import { SHAPES, shapeStroke, type ShapeKind } from "./shapes";

export type Tool = "pen" | "eraser" | "lasso" | "shape" | "hand" | "laser";

export interface Prefs {
  tool: Tool;
  brush: BrushId;
  color: string;
  color2: string;
  sizes: Partial<Record<BrushId, number>>;
  eraser: number;
  shape: ShapeKind;
  fingerDraws: boolean;
  stabilizer: number;
  holdSelect: boolean;
  holdLine: boolean;
}

const PREF_KEY = "bobbywriter-ink";
const DEFAULTS: Prefs = {
  tool: "pen", brush: "fountain", color: "#14213d", color2: "#e93d82", sizes: {}, eraser: 22,
  shape: "line", fingerDraws: false, stabilizer: 0.25, holdSelect: true, holdLine: true,
};
export const loadPrefs = (): Prefs => {
  try {
    return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(PREF_KEY) ?? "{}") };
  } catch {
    return { ...DEFAULTS };
  }
};

interface Sel { ids: Set<string>; box: Box; dx: number; dy: number; sc: number }

type Action =
  | { kind: "draw"; id: number; stroke: Stroke; screen: Pt[]; anchor: Pt; timer: number; held: boolean; snap: boolean; sx: number; sy: number }
  | { kind: "erase"; id: number; removed: Set<string> }
  | { kind: "lasso"; id: number; poly: Pt[] }
  | { kind: "shape"; id: number; a: Pt; b: Pt }
  | { kind: "laser"; id: number }
  | { kind: "pan"; id: number; lx: number; ly: number }
  | { kind: "pinch"; cx: number; cy: number; d: number; view: InkDoc["view"] }
  | { kind: "selmove"; id: number; lx: number; ly: number }
  | { kind: "selscale"; id: number; ox: number; oy: number; d0: number; sc0: number };

let clipboard: Stroke[] = [];
const uid = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
const clamp = (v: number, a: number, b: number) => Math.min(b, Math.max(a, v));

export class InkEditor {
  readonly prefs: Prefs;
  private doc: InkDoc;
  private el: HTMLElement;
  private stage: HTMLElement;
  private base: HTMLCanvasElement;
  private over: HTMLCanvasElement;
  private bctx: CanvasRenderingContext2D;
  private octx: CanvasRenderingContext2D;
  private bar: Toolbar;
  private selbar: HTMLElement;
  private ro: ResizeObserver;
  private R = { x: 0, y: 0, s: 1 };
  private hist: Stroke[][];
  private hi = 0;
  private ptrs = new Map<number, { type: string; x: number; y: number; sx: number; sy: number }>();
  private action: Action | null = null;
  private sel: Sel | null = null;
  private hover: { x: number; y: number } | null = null;
  private hidden = new Set<string>();
  private trail: { x: number; y: number; t: number }[] = [];
  private lastPen = 0;
  private penDown = false;
  private space = false;
  private tap: { t: number; maxN: number; moved: number; s0: number } | null = null;
  private baseQueued = false;
  private overQueued = false;
  private settle = 0;
  private saveTimer = 0;
  private dirty = false;
  private toastTimer = 0;
  private offKeys: () => void;

  constructor(host: HTMLElement, doc: InkDoc, private onChange: (d: InkDoc) => void) {
    this.doc = doc;
    this.prefs = loadPrefs();
    this.hist = [doc.strokes];
    host.innerHTML = "";
    this.el = document.createElement("div");
    this.el.className = "ink";
    this.el.innerHTML = `<div class="ink-stage"><canvas class="ink-base"></canvas><canvas class="ink-over"></canvas></div>
      <div class="ink-selbar" hidden></div><div class="ink-toast" hidden></div>`;
    host.appendChild(this.el);
    this.stage = this.el.querySelector(".ink-stage")!;
    this.base = this.el.querySelector(".ink-base")!;
    this.over = this.el.querySelector(".ink-over")!;
    this.selbar = this.el.querySelector(".ink-selbar")!;
    this.bctx = this.base.getContext("2d")!;
    this.octx = this.over.getContext("2d")!;
    this.bar = buildToolbar(this.el, this);
    this.buildSelbar();

    const o = this.over;
    o.addEventListener("pointerdown", (e) => this.down(e));
    o.addEventListener("pointermove", (e) => this.move(e));
    o.addEventListener("pointerup", (e) => this.up(e, false));
    o.addEventListener("pointercancel", (e) => this.up(e, true));
    o.addEventListener("pointerleave", () => { if (!this.action) { this.hover = null; this.queueOver(); } });
    o.addEventListener("wheel", (e) => this.wheel(e), { passive: false });
    o.addEventListener("contextmenu", (e) => e.preventDefault());

    const key = (e: KeyboardEvent) => this.key(e);
    const keyUp = (e: KeyboardEvent) => { if (e.code === "Space") this.space = false; };
    addEventListener("keydown", key);
    addEventListener("keyup", keyUp);
    this.offKeys = () => { removeEventListener("keydown", key); removeEventListener("keyup", keyUp); };

    this.ro = new ResizeObserver(() => this.resize());
    this.ro.observe(this.stage);
    this.resize();
    this.applyBackground();
    this.bar.sync();
  }

  destroy() {
    this.offKeys();
    this.ro.disconnect();
    clearTimeout(this.saveTimer);
    if (this.dirty) this.onChange(this.doc);
  }

  /* ---------- public API used by the toolbar ---------- */
  get view() { return this.doc.view; }
  get bg() { return this.doc.bg; }
  get paper() { return this.doc.paper; }
  get canUndo() { return this.hi > 0; }
  get canRedo() { return this.hi < this.hist.length - 1; }
  get hasSelection() { return !!this.sel; }
  get clipboardSize() { return clipboard.length; }
  get size() { return this.prefs.sizes[this.prefs.brush] ?? brushDef(this.prefs.brush).size; }

  setPref<K extends keyof Prefs>(k: K, v: Prefs[K]) {
    this.prefs[k] = v;
    localStorage.setItem(PREF_KEY, JSON.stringify(this.prefs));
    this.bar.sync();
    this.queueOver();
  }
  setSize(v: number) {
    this.setPref("sizes", { ...this.prefs.sizes, [this.prefs.brush]: v });
  }
  setTool(t: Tool) {
    if (t !== "lasso") this.deselect();
    this.setPref("tool", t);
  }
  setBg(bg: InkDoc["bg"]) { this.doc.bg = bg; this.applyBackground(); this.touched(); }
  setPaper(p: InkDoc["paper"]) { this.doc.paper = p; this.applyBackground(); this.queueBase(); this.touched(); }

  undo() {
    if (!this.canUndo) return;
    this.deselect();
    this.doc.strokes = this.hist[--this.hi];
    this.queueBase(); this.touched(); this.bar.sync();
  }
  redo() {
    if (!this.canRedo) return;
    this.deselect();
    this.doc.strokes = this.hist[++this.hi];
    this.queueBase(); this.touched(); this.bar.sync();
  }
  clearPage() {
    this.deselect();
    this.commit([]);
  }
  fit() {
    const all = this.doc.strokes;
    if (!all.length) return this.resetView();
    let box = strokeBox(all[0]);
    for (const s of all) box = unionBox(box, strokeBox(s));
    const w = this.stage.clientWidth, h = this.stage.clientHeight;
    const s = clamp(Math.min((w - 80) / (box.x1 - box.x0 || 1), (h - 160) / (box.y1 - box.y0 || 1)), 0.1, 3);
    this.setView({ s, x: (w - (box.x1 - box.x0) * s) / 2 - box.x0 * s, y: (h - (box.y1 - box.y0) * s) / 2 - box.y0 * s });
  }
  resetView() { this.setView({ x: 40, y: 40, s: 1 }); }
  zoomBy(f: number) {
    const w = this.stage.clientWidth / 2, h = this.stage.clientHeight / 2;
    this.zoomAt(w, h, f);
  }
  exportPng() {
    const box = this.doc.strokes.length ? this.doc.strokes.map(strokeBox).reduce(unionBox) : null;
    if (!box) return this.toast("Nothing to export yet");
    const m = 40, sc = 2;
    const w = Math.min(Math.ceil((box.x1 - box.x0 + m * 2) * sc), 8000), h = Math.min(Math.ceil((box.y1 - box.y0 + m * 2) * sc), 8000);
    const c = renderToCanvas({ ...this.doc, strokes: this.doc.strokes }, w, h, m * sc, sc);
    c.toBlob((b) => {
      if (!b) return;
      const a = document.createElement("a");
      a.href = URL.createObjectURL(b);
      a.download = "bobbywriter-page.png";
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 4000);
    });
  }
  paste() {
    if (!clipboard.length) return this.toast("Clipboard is empty");
    const box = clipboard.map(strokeBox).reduce(unionBox);
    const cx = (this.stage.clientWidth / 2 - this.doc.view.x) / this.doc.view.s;
    const cy = (this.stage.clientHeight / 2 - this.doc.view.y) / this.doc.view.s;
    const dx = cx - (box.x0 + box.x1) / 2, dy = cy - (box.y0 + box.y1) / 2;
    const copies = clipboard.map((s) => this.shift(s, dx, dy, true));
    this.deselect();
    this.commit([...this.doc.strokes, ...copies]);
    this.selectIds(new Set(copies.map((s) => s.id)));
    this.setPref("tool", "lasso");
  }
  toast(msg: string) {
    const t = this.el.querySelector<HTMLElement>(".ink-toast")!;
    t.textContent = msg;
    t.hidden = false;
    clearTimeout(this.toastTimer);
    this.toastTimer = window.setTimeout(() => (t.hidden = true), 1800);
  }

  /* ---------- view ---------- */
  private setView(v: InkDoc["view"]) {
    this.doc.view = v;
    this.deferRender();
    this.touched();
  }
  private zoomAt(sx: number, sy: number, f: number) {
    const v = this.doc.view;
    const s = clamp(v.s * f, 0.08, 8);
    const k = s / v.s;
    this.setView({ s, x: sx - (sx - v.x) * k, y: sy - (sy - v.y) * k });
  }
  /** Cheap during gestures: move the cached bitmap with CSS, repaint when settled. */
  private deferRender() {
    const v = this.doc.view, R = this.R;
    const k = v.s / R.s;
    this.base.style.transformOrigin = "0 0";
    this.base.style.transform = `translate(${v.x - R.x * k}px, ${v.y - R.y * k}px) scale(${k})`;
    this.applyBackground();
    this.queueOver();
    clearTimeout(this.settle);
    this.settle = window.setTimeout(() => this.queueBase(), 120);
  }
  private applyBackground() {
    const { view: v, bg, paper } = this.doc;
    const p = PAPERS[paper];
    const g = GRID * v.s;
    const st = this.stage.style;
    st.backgroundColor = p.bg;
    if (bg === "blank" || g < 9) {
      st.backgroundImage = "none";
    } else if (bg === "ruled") {
      st.backgroundImage = `linear-gradient(to bottom, transparent calc(100% - 1px), ${p.line} 0)`;
      st.backgroundSize = `100% ${g}px`;
      st.backgroundPosition = `0 ${v.y % g}px`;
    } else if (bg === "grid") {
      st.backgroundImage = `linear-gradient(to bottom, transparent calc(100% - 1px), ${p.line} 0), linear-gradient(to right, transparent calc(100% - 1px), ${p.line} 0)`;
      st.backgroundSize = `${g}px ${g}px`;
      st.backgroundPosition = `${v.x % g}px ${v.y % g}px`;
    } else {
      st.backgroundImage = `radial-gradient(circle, ${p.line} 1.3px, transparent 1.6px)`;
      st.backgroundSize = `${g}px ${g}px`;
      st.backgroundPosition = `${(v.x % g) - g / 2}px ${(v.y % g) - g / 2}px`;
    }
    this.el.classList.toggle("dark", p.dark);
  }
  private resize() {
    const dpr = devicePixelRatio || 1;
    const w = this.stage.clientWidth, h = this.stage.clientHeight;
    for (const c of [this.base, this.over]) {
      c.width = Math.max(1, Math.round(w * dpr));
      c.height = Math.max(1, Math.round(h * dpr));
      c.style.width = w + "px";
      c.style.height = h + "px";
    }
    this.renderBase();
    this.renderOver();
  }

  /* ---------- rendering ---------- */
  private queueBase() {
    if (this.baseQueued) return;
    this.baseQueued = true;
    requestAnimationFrame(() => { this.baseQueued = false; this.renderBase(); });
  }
  private queueOver() {
    if (this.overQueued) return;
    this.overQueued = true;
    requestAnimationFrame(() => { this.overQueued = false; this.renderOver(); });
  }
  private renderBase() {
    const dpr = devicePixelRatio || 1;
    const v = this.doc.view;
    const ctx = this.bctx;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, this.base.width, this.base.height);
    ctx.setTransform(dpr * v.s, 0, 0, dpr * v.s, dpr * v.x, dpr * v.y);
    const vp: Box = { x0: -v.x / v.s, y0: -v.y / v.s, x1: (this.stage.clientWidth - v.x) / v.s, y1: (this.stage.clientHeight - v.y) / v.s };
    const dark = PAPERS[this.doc.paper].dark;
    for (const s of this.doc.strokes) {
      if (this.hidden.has(s.id) || this.sel?.ids.has(s.id)) continue;
      if (!boxesOverlap(strokeBox(s), vp)) continue;
      drawStroke(ctx, s, { scale: v.s, dark });
    }
    this.R = { ...v };
    this.base.style.transform = "";
  }
  private liveStroke(): Stroke | null {
    const a = this.action;
    if (a?.kind === "draw") return a.stroke;
    if (a?.kind === "shape") return shapeStroke(this.prefs.shape, a.a, a.b, this.template());
    return null;
  }
  private renderOver() {
    const dpr = devicePixelRatio || 1;
    const v = this.doc.view;
    const ctx = this.octx;
    const dark = PAPERS[this.doc.paper].dark;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, this.over.width, this.over.height);
    ctx.setTransform(dpr * v.s, 0, 0, dpr * v.s, dpr * v.x, dpr * v.y);
    const live = this.liveStroke();
    if (live) drawStroke(ctx, live, { scale: v.s, dark });
    const sel = this.sel;
    if (sel) {
      ctx.save();
      ctx.translate(sel.box.x0 + sel.dx, sel.box.y0 + sel.dy);
      ctx.scale(sel.sc, sel.sc);
      ctx.translate(-sel.box.x0, -sel.box.y0);
      for (const s of this.doc.strokes) if (sel.ids.has(s.id)) drawStroke(ctx, s, { scale: v.s * sel.sc, dark });
      ctx.restore();
    }
    // Screen-space overlays
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const accent = dark ? "#8fb6ff" : "#3a70b8";
    const a = this.action;
    if (a?.kind === "lasso") {
      ctx.strokeStyle = accent; ctx.lineWidth = 2; ctx.setLineDash([7, 5]);
      ctx.beginPath();
      a.poly.forEach((p, i) => { const x = p.x * v.s + v.x, y = p.y * v.s + v.y; i ? ctx.lineTo(x, y) : ctx.moveTo(x, y); });
      ctx.stroke(); ctx.setLineDash([]);
    }
    if (a?.kind === "draw" && a.held) {
      ctx.fillStyle = accent; ctx.globalAlpha = 0.25;
      ctx.beginPath(); ctx.arc(a.sx, a.sy, 22, 0, Math.PI * 2); ctx.fill(); ctx.globalAlpha = 1;
    }
    if (sel) {
      const b = this.selScreenBox();
      ctx.strokeStyle = accent; ctx.lineWidth = 1.5; ctx.setLineDash([6, 4]);
      ctx.strokeRect(b.x0, b.y0, b.x1 - b.x0, b.y1 - b.y0); ctx.setLineDash([]);
      ctx.fillStyle = dark ? "#14161b" : "#fff"; ctx.strokeStyle = accent; ctx.lineWidth = 2;
      for (const [x, y] of [[b.x0, b.y0], [b.x1, b.y0], [b.x0, b.y1]]) { ctx.beginPath(); ctx.arc(x, y, 4, 0, 7); ctx.fill(); ctx.stroke(); }
      ctx.beginPath(); ctx.arc(b.x1, b.y1, 9, 0, 7); ctx.fillStyle = accent; ctx.fill();
      this.placeSelbar(b);
    }
    if (this.trail.length) {
      const now = performance.now();
      this.trail = this.trail.filter((p) => now - p.t < 900);
      ctx.lineCap = "round"; ctx.lineJoin = "round";
      for (let i = 1; i < this.trail.length; i++) {
        const age = (now - this.trail[i].t) / 900;
        ctx.strokeStyle = `rgba(255,60,60,${1 - age})`; ctx.lineWidth = 7 * (1 - age) + 1.5;
        ctx.beginPath(); ctx.moveTo(this.trail[i - 1].x, this.trail[i - 1].y); ctx.lineTo(this.trail[i].x, this.trail[i].y); ctx.stroke();
      }
      if (this.trail.length) this.queueOver();
    }
    if (this.hover && (!a || a.kind === "erase")) this.drawCursor(ctx, dark);
  }
  private drawCursor(ctx: CanvasRenderingContext2D, dark: boolean) {
    const h = this.hover!;
    const t = this.effectiveTool();
    ctx.lineWidth = 1.5;
    ctx.strokeStyle = dark ? "rgba(255,255,255,0.85)" : "rgba(20,33,61,0.8)";
    if (t === "pen") {
      const r = Math.max(this.size * this.doc.view.s * 0.5, 2.5);
      ctx.beginPath(); ctx.arc(h.x, h.y, r, 0, 7); ctx.stroke();
      ctx.fillStyle = this.prefs.color; ctx.beginPath(); ctx.arc(h.x, h.y, 1.6, 0, 7); ctx.fill();
    } else if (t === "eraser") {
      ctx.setLineDash([4, 3]); ctx.beginPath(); ctx.arc(h.x, h.y, this.prefs.eraser / 2, 0, 7); ctx.stroke(); ctx.setLineDash([]);
    } else if (t !== "hand") {
      ctx.beginPath(); ctx.moveTo(h.x - 8, h.y); ctx.lineTo(h.x + 8, h.y); ctx.moveTo(h.x, h.y - 8); ctx.lineTo(h.x, h.y + 8); ctx.stroke();
    }
  }

  /* ---------- input ---------- */
  private effectiveTool(): Tool {
    return this.tempEraser ? "eraser" : this.prefs.tool;
  }
  private tempEraser = false;
  private pos(e: PointerEvent) {
    const r = this.over.getBoundingClientRect();
    return { x: e.clientX - r.left, y: e.clientY - r.top };
  }
  private world(sx: number, sy: number): Pt {
    const v = this.doc.view;
    return { x: (sx - v.x) / v.s, y: (sy - v.y) / v.s };
  }
  private template() {
    const p = this.prefs;
    return { brush: p.brush, color: p.color, color2: p.color2, size: this.size };
  }
  private press(e: PointerEvent) {
    if (e.pointerType === "pen") return Math.max(e.pressure || 0, 0.02);
    return 0.5;
  }

  private down(e: PointerEvent) {
    this.bar.closePop();
    const { x, y } = this.pos(e);
    const now = performance.now();
    try { this.over.setPointerCapture(e.pointerId); } catch { /* synthetic pointers */ }
    if (e.pointerType === "touch") {
      // Palm rejection: ignore touches while the pen is down or just moved, and big contact patches.
      if (this.penDown || now - this.lastPen < 300 || (e.width > 45 && e.height > 45)) return;
      this.ptrs.set(e.pointerId, { type: "touch", x, y, sx: x, sy: y });
      const n = this.touchCount();
      if (n === 1) this.tap = { t: now, maxN: 1, moved: 0, s0: this.doc.view.s };
      else if (this.tap && now - this.tap.t < 250) this.tap.maxN = Math.max(this.tap.maxN, n);
      else this.tap = null;
      if (n >= 2) {
        this.cancelAction();
        const [a, b] = this.touches();
        this.action = { kind: "pinch", cx: (a.x + b.x) / 2, cy: (a.y + b.y) / 2, d: Math.hypot(a.x - b.x, a.y - b.y) || 1, view: { ...this.doc.view } };
        return;
      }
      if (this.prefs.fingerDraws && this.prefs.tool !== "hand") this.begin(e, x, y, false);
      else this.action = { kind: "pan", id: e.pointerId, lx: x, ly: y };
      return;
    }
    if (e.pointerType === "pen") { this.penDown = true; this.lastPen = now; }
    this.ptrs.set(e.pointerId, { type: e.pointerType, x, y, sx: x, sy: y });
    if (e.pointerType === "mouse" && (e.button === 1 || this.space)) {
      this.action = { kind: "pan", id: e.pointerId, lx: x, ly: y };
      return;
    }
    if (e.pointerType === "mouse" && e.button !== 0) return;
    this.tempEraser = e.pointerType === "pen" && (e.buttons & 32) !== 0 || (e.pointerType === "pen" && (e.buttons & 2) !== 0);
    this.begin(e, x, y, true);
  }

  private begin(e: PointerEvent, sx: number, sy: number, allowSel: boolean) {
    const tool = this.effectiveTool();
    const w = this.world(sx, sy);
    if (this.sel && tool !== "eraser") {
      const b = this.selScreenBox();
      if (Math.hypot(sx - b.x1, sy - b.y1) < 22) {
        const ox = this.sel.box.x0 + this.sel.dx, oy = this.sel.box.y0 + this.sel.dy;
        const v = this.doc.view;
        this.action = { kind: "selscale", id: e.pointerId, ox: ox * v.s + v.x, oy: oy * v.s + v.y, d0: Math.hypot(sx - (ox * v.s + v.x), sy - (oy * v.s + v.y)) || 1, sc0: this.sel.sc };
        return;
      }
      if (allowSel && sx >= b.x0 && sx <= b.x1 && sy >= b.y0 && sy <= b.y1) {
        this.action = { kind: "selmove", id: e.pointerId, lx: sx, ly: sy };
        return;
      }
      this.deselect();
    }
    if (tool === "pen") {
      const stroke: Stroke = { id: uid(), brush: this.prefs.brush, color: this.prefs.color, color2: this.prefs.color2, size: this.size, pts: [w.x, w.y, this.press(e)], seed: (Math.random() * 2 ** 31) | 0 };
      this.action = { kind: "draw", id: e.pointerId, stroke, screen: [{ x: sx, y: sy }], anchor: { x: sx, y: sy }, timer: 0, held: false, snap: false, sx, sy };
      this.armHold();
    } else if (tool === "eraser") {
      this.action = { kind: "erase", id: e.pointerId, removed: new Set() };
      this.eraseAt(w);
    } else if (tool === "lasso") {
      this.action = { kind: "lasso", id: e.pointerId, poly: [w] };
    } else if (tool === "shape") {
      this.action = { kind: "shape", id: e.pointerId, a: w, b: w };
    } else if (tool === "laser") {
      this.action = { kind: "laser", id: e.pointerId };
      this.trail.push({ x: sx, y: sy, t: performance.now() });
    } else {
      this.action = { kind: "pan", id: e.pointerId, lx: sx, ly: sy };
    }
    this.queueOver();
  }

  private touches() { return [...this.ptrs.values()].filter((p) => p.type === "touch"); }
  private touchCount() { return this.touches().length; }

  private move(e: PointerEvent) {
    const known = this.ptrs.get(e.pointerId);
    const { x, y } = this.pos(e);
    if (e.pointerType === "pen") this.lastPen = performance.now();
    if (!known) {
      if (e.pointerType !== "touch") {
        this.hover = { x, y };
        this.tempEraser = e.pointerType === "pen" && (e.buttons & 32) !== 0;
        this.queueOver();
      }
      return;
    }
    if (known.type === "touch" && this.tap) this.tap.moved = Math.max(this.tap.moved, Math.hypot(x - known.sx, y - known.sy));
    known.x = x; known.y = y;
    const a = this.action;
    if (!a) return;
    if (a.kind === "pinch") {
      const [p, q] = this.touches();
      if (!p || !q) return;
      const cx = (p.x + q.x) / 2, cy = (p.y + q.y) / 2, d = Math.hypot(p.x - q.x, p.y - q.y) || 1;
      const s = clamp(a.view.s * (d / a.d), 0.08, 8), k = s / a.view.s;
      this.setView({ s, x: cx - (a.cx - a.view.x) * k, y: cy - (a.cy - a.view.y) * k });
      return;
    }
    if (a.kind !== "pan" && "id" in a && a.id !== e.pointerId) return;
    const evs = e.getCoalescedEvents?.().length ? e.getCoalescedEvents() : [e];
    if (a.kind === "pan") {
      const v = this.doc.view;
      this.setView({ ...v, x: v.x + x - a.lx, y: v.y + y - a.ly });
      a.lx = x; a.ly = y;
    } else if (a.kind === "draw") {
      this.hover = { x, y };
      for (const ce of evs) this.extend(a, ce);
      this.queueOver();
    } else if (a.kind === "erase") {
      for (const ce of evs) { const p = this.pos(ce); this.eraseAt(this.world(p.x, p.y)); }
    } else if (a.kind === "lasso") {
      for (const ce of evs) { const p = this.pos(ce); a.poly.push(this.world(p.x, p.y)); }
      this.queueOver();
    } else if (a.kind === "shape") {
      a.b = this.world(x, y);
      this.queueOver();
    } else if (a.kind === "laser") {
      for (const ce of evs) { const p = this.pos(ce); this.trail.push({ x: p.x, y: p.y, t: performance.now() }); }
      this.queueOver();
    } else if (a.kind === "selmove" && this.sel) {
      this.sel.dx += (x - a.lx) / this.doc.view.s; this.sel.dy += (y - a.ly) / this.doc.view.s;
      a.lx = x; a.ly = y;
      this.queueOver();
    } else if (a.kind === "selscale" && this.sel) {
      this.sel.sc = clamp(a.sc0 * (Math.hypot(x - a.ox, y - a.oy) / a.d0), 0.1, 10);
      this.queueOver();
    }
  }

  private extend(a: Extract<Action, { kind: "draw" }>, e: PointerEvent) {
    const p = this.pos(e);
    const pts = a.stroke.pts;
    const n = pts.length / 3;
    const w = this.world(p.x, p.y);
    a.sx = p.x; a.sy = p.y;
    if (a.snap) {
      const first = { x: pts[0], y: pts[1] };
      a.stroke.pts = [first.x, first.y, 0.5, w.x, w.y, 0.5];
      return;
    }
    const k = this.prefs.stabilizer;
    const lx = pts[(n - 1) * 3], ly = pts[(n - 1) * 3 + 1], lp = pts[(n - 1) * 3 + 2];
    const nx = lx + (w.x - lx) * (1 - k), ny = ly + (w.y - ly) * (1 - k);
    const np = lp * 0.55 + this.press(e) * 0.45;
    if (Math.hypot(nx - lx, ny - ly) * this.doc.view.s < 0.7) return;
    pts.push(nx, ny, np);
    a.screen.push({ x: p.x, y: p.y });
    if (Math.hypot(p.x - a.anchor.x, p.y - a.anchor.y) > 5) {
      a.anchor = { x: p.x, y: p.y };
      this.armHold();
    }
  }
  private armHold() {
    const a = this.action;
    if (a?.kind !== "draw") return;
    clearTimeout(a.timer);
    a.timer = window.setTimeout(() => this.onHold(), 560);
  }
  /** Pen stopped moving: circle selects, a straight stroke snaps to a line. */
  private onHold() {
    const a = this.action;
    if (a?.kind !== "draw" || a.held) return;
    const pts = a.stroke.pts;
    if (this.prefs.holdSelect && isClosedLoop(a.screen)) {
      const poly: Pt[] = [];
      for (let i = 0; i < pts.length; i += 3) poly.push({ x: pts[i], y: pts[i + 1] });
      const ids = new Set<string>();
      for (const s of this.doc.strokes) if (shareInside(s.pts, poly) >= 0.5) ids.add(s.id);
      a.held = true;
      a.stroke.pts = [pts[0], pts[1], 0.5];
      navigator.vibrate?.(14);
      if (ids.size) { this.selectIds(ids); a.stroke.pts = []; this.toast(`${ids.size} selected`); }
      else this.toast("Nothing inside that circle");
      a.stroke.pts = [];
      this.queueOver();
      return;
    }
    if (this.prefs.holdLine && a.screen.length > 6 && straightness(a.screen) > 0.88) {
      a.snap = true; a.held = true;
      const n = pts.length / 3;
      a.stroke.pts = [pts[0], pts[1], 0.5, pts[(n - 1) * 3], pts[(n - 1) * 3 + 1], 0.5];
      navigator.vibrate?.(10);
      this.queueOver();
    }
  }

  private cancelAction() {
    const a = this.action;
    if (a?.kind === "draw") clearTimeout(a.timer);
    if (a?.kind === "erase") { this.hidden.clear(); this.queueBase(); }
    this.action = null;
    this.queueOver();
  }

  private up(e: PointerEvent, cancelled: boolean) {
    const known = this.ptrs.get(e.pointerId);
    if (e.pointerType === "pen") { this.penDown = false; this.lastPen = performance.now(); }
    if (known) this.ptrs.delete(e.pointerId);
    const a = this.action;
    if (a?.kind === "pinch") {
      if (this.touchCount() < 2) this.action = null;
    } else if (a && "id" in a && a.id === e.pointerId) {
      if (cancelled) this.cancelAction();
      else this.finish(a);
    }
    if (known?.type === "touch" && this.touchCount() === 0 && this.tap) {
      const t = this.tap;
      this.tap = null;
      const fast = performance.now() - t.t < 380 && t.moved < 14 && Math.abs(this.doc.view.s / t.s0 - 1) < 0.03;
      if (fast && !cancelled) {
        if (t.maxN === 2) { this.undo(); this.toast("Undo"); }
        else if (t.maxN === 3) { this.redo(); this.toast("Redo"); }
      }
    }
    if (e.pointerType !== "touch" && !this.ptrs.size) this.tempEraser = false;
  }

  private finish(a: Action) {
    this.action = null;
    if (a.kind === "draw") {
      clearTimeout(a.timer);
      if (a.stroke.pts.length) this.commit([...this.doc.strokes, { ...a.stroke, pts: a.stroke.pts.slice() }]);
    } else if (a.kind === "erase") {
      const keep = this.doc.strokes.filter((s) => !a.removed.has(s.id));
      this.hidden.clear();
      if (a.removed.size) this.commit(keep);
    } else if (a.kind === "lasso") {
      const ids = new Set<string>();
      for (const s of this.doc.strokes) if (shareInside(s.pts, a.poly) >= 0.5) ids.add(s.id);
      if (ids.size) this.selectIds(ids);
    } else if (a.kind === "shape") {
      if (Math.hypot(a.b.x - a.a.x, a.b.y - a.a.y) * this.doc.view.s > 6) this.commit([...this.doc.strokes, shapeStroke(this.prefs.shape, a.a, a.b, this.template())]);
    } else if (a.kind === "selmove" || a.kind === "selscale") {
      this.applySel();
    }
    this.queueOver();
  }

  private wheel(e: WheelEvent) {
    e.preventDefault();
    const { left, top } = this.over.getBoundingClientRect();
    if (e.ctrlKey || e.metaKey) this.zoomAt(e.clientX - left, e.clientY - top, Math.exp(-e.deltaY * 0.01));
    else this.setView({ ...this.doc.view, x: this.doc.view.x - e.deltaX, y: this.doc.view.y - e.deltaY });
  }

  private key(e: KeyboardEvent) {
    const t = e.target as HTMLElement;
    if (t && /INPUT|TEXTAREA|SELECT/.test(t.tagName)) return;
    if (!this.el.isConnected) return;
    const mod = e.ctrlKey || e.metaKey;
    if (e.code === "Space") { this.space = true; e.preventDefault(); }
    else if (mod && e.key.toLowerCase() === "z") { e.preventDefault(); e.shiftKey ? this.redo() : this.undo(); }
    else if (mod && e.key.toLowerCase() === "y") { e.preventDefault(); this.redo(); }
    else if (mod && e.key.toLowerCase() === "c" && this.sel) this.copySel();
    else if (mod && e.key.toLowerCase() === "x" && this.sel) { this.copySel(); this.deleteSel(); }
    else if (mod && e.key.toLowerCase() === "v") { e.preventDefault(); this.paste(); }
    else if ((e.key === "Delete" || e.key === "Backspace") && this.sel) this.deleteSel();
    else if (e.key === "Escape") { this.deselect(); this.bar.closePop(); }
    else if (!mod) {
      const m: Record<string, Tool> = { p: "pen", e: "eraser", l: "lasso", s: "shape", h: "hand" };
      if (m[e.key.toLowerCase()]) this.setTool(m[e.key.toLowerCase()]);
    }
  }

  /* ---------- editing ---------- */
  private commit(next: Stroke[]) {
    this.hist = this.hist.slice(0, this.hi + 1);
    this.hist.push(next);
    if (this.hist.length > 200) this.hist.shift();
    this.hi = this.hist.length - 1;
    this.doc.strokes = next;
    this.queueBase();
    this.touched();
    this.bar.sync();
  }
  private touched() {
    this.dirty = true;
    clearTimeout(this.saveTimer);
    this.saveTimer = window.setTimeout(() => { this.dirty = false; this.onChange(this.doc); }, 500);
  }
  private eraseAt(w: Pt) {
    const a = this.action;
    if (a?.kind !== "erase") return;
    const r = this.prefs.eraser / 2 / this.doc.view.s;
    let changed = false;
    for (const s of this.doc.strokes) {
      if (a.removed.has(s.id)) continue;
      const b = strokeBox(s);
      if (w.x < b.x0 - r || w.x > b.x1 + r || w.y < b.y0 - r || w.y > b.y1 + r) continue;
      if (circleHitsStroke(s.pts, w.x, w.y, r + s.size / 2)) { a.removed.add(s.id); this.hidden.add(s.id); changed = true; }
    }
    if (changed) this.queueBase();
  }
  private shift(s: Stroke, dx: number, dy: number, fresh = false): Stroke {
    return this.xform(s, 0, 0, dx, dy, 1, fresh);
  }
  private xform(s: Stroke, ox: number, oy: number, dx: number, dy: number, sc: number, fresh = false): Stroke {
    const pts = s.pts.slice();
    for (let i = 0; i < pts.length; i += 3) {
      pts[i] = ox + (pts[i] - ox) * sc + dx;
      pts[i + 1] = oy + (pts[i + 1] - oy) * sc + dy;
    }
    return { ...s, id: fresh ? uid() : s.id, pts, size: s.size * sc };
  }

  private selectIds(ids: Set<string>) {
    const strokes = this.doc.strokes.filter((s) => ids.has(s.id));
    if (!strokes.length) return this.deselect();
    const box = strokes.map(strokeBox).reduce(unionBox);
    // Use the points' own bounds so handles hug the ink, not its glow.
    const raw = strokes.map((s) => bboxOf(s.pts)).reduce(unionBox);
    void box;
    this.sel = { ids, box: raw, dx: 0, dy: 0, sc: 1 };
    this.queueBase();
    this.queueOver();
    this.bar.sync();
  }
  private deselect() {
    if (!this.sel) return;
    this.applySel();
    this.sel = null;
    this.selbar.hidden = true;
    this.queueBase();
    this.queueOver();
    this.bar.sync();
  }
  /** Bake a pending move/scale into the strokes (one history step). */
  private applySel() {
    const s = this.sel;
    if (!s || (s.dx === 0 && s.dy === 0 && s.sc === 1)) return;
    const next = this.doc.strokes.map((st) => (s.ids.has(st.id) ? this.xform(st, s.box.x0, s.box.y0, s.dx, s.dy, s.sc) : st));
    const sel = next.filter((st) => s.ids.has(st.id));
    this.sel = { ids: s.ids, box: sel.map((st) => bboxOf(st.pts)).reduce(unionBox), dx: 0, dy: 0, sc: 1 };
    this.commit(next);
  }
  private selStrokes() { return this.doc.strokes.filter((s) => this.sel?.ids.has(s.id)); }
  private selScreenBox(): Box {
    const s = this.sel!, v = this.doc.view;
    const x0 = (s.box.x0 + s.dx) * v.s + v.x, y0 = (s.box.y0 + s.dy) * v.s + v.y;
    const pad = 8;
    return { x0: x0 - pad, y0: y0 - pad, x1: x0 + (s.box.x1 - s.box.x0) * s.sc * v.s + pad, y1: y0 + (s.box.y1 - s.box.y0) * s.sc * v.s + pad };
  }
  private copySel() { clipboard = this.selStrokes(); this.toast("Copied"); this.bar.sync(); }
  private deleteSel() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    this.sel = null;
    this.selbar.hidden = true;
    this.commit(this.doc.strokes.filter((s) => !ids.has(s.id)));
    this.queueOver();
  }
  private duplicateSel() {
    if (!this.sel) return;
    this.applySel();
    const copies = this.selStrokes().map((s) => this.shift(s, 28, 28, true));
    this.commit([...this.doc.strokes, ...copies]);
    this.selectIds(new Set(copies.map((s) => s.id)));
  }
  private recolorSel() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids, c = this.prefs.color;
    this.commit(this.doc.strokes.map((s) => (ids.has(s.id) && !brushDef(s.brush).fixedColor ? { ...s, color: c } : s)));
  }
  private toFront() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    this.commit([...this.doc.strokes.filter((s) => !ids.has(s.id)), ...this.doc.strokes.filter((s) => ids.has(s.id))]);
  }
  private buildSelbar() {
    const items: [string, string, () => void][] = [
      ["Duplicate", "⧉", () => this.duplicateSel()],
      ["Copy", "⎘", () => this.copySel()],
      ["Cut", "✂", () => { this.copySel(); this.deleteSel(); }],
      ["Recolor with current color", "◐", () => this.recolorSel()],
      ["Bring to front", "⇧", () => this.toFront()],
      ["Delete", "🗑", () => this.deleteSel()],
      ["Done", "✓", () => this.deselect()],
    ];
    for (const [title, label, fn] of items) {
      const b = document.createElement("button");
      b.title = title; b.textContent = label;
      b.addEventListener("pointerdown", (e) => e.stopPropagation());
      b.addEventListener("click", fn);
      this.selbar.appendChild(b);
    }
  }
  private placeSelbar(b: Box) {
    const bar = this.selbar;
    bar.hidden = false;
    const w = this.stage.clientWidth;
    const bw = bar.offsetWidth || 260;
    bar.style.left = `${clamp((b.x0 + b.x1) / 2 - bw / 2, 8, w - bw - 8)}px`;
    bar.style.top = `${Math.max(b.y0 - 54, 8)}px`;
  }
}

export { BRUSHES, SHAPES };
