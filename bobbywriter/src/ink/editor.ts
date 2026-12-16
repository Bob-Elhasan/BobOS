import { brushDef, drawStroke, withAlpha, type BrushId, type Stroke } from "./brushes";
import {
  GRID, PAPERS, SHEET_GAP, blobIds, contentBox, drawObject, fitEndless, hasSheets, layerOf, objBox, renderScene,
  STICKY_INK, STICKY_PAD, renderToCanvas, sheetFrom, sheetIndexAt, sheetRects, sizeFor, strokeBox, textFont, wrapText,
  type Flow, type InkDoc, type Layer, type PageObject, type PageSetup, type Sheet,
} from "./doc";
import {
  bboxOf, boxesOverlap, circleHitsStroke, eraseSplit, isClosedLoop, pointInPoly, recognizeOpen, recognizeShape, shareInside,
  straightness, unionBox, type Box, type Pt,
} from "./geometry";
import { onImagesReady, preloadImages } from "./images";
import { buildPdf } from "./pdf";
import { fileName, inkPages } from "../share/exporter";
import { saveBlob } from "./save";
import { cleanUp, shapeStroke, type ShapeKind } from "./shapes";
import type { Template } from "./templates";
import { buildToolbar, type Toolbar } from "./toolbar";
import { storeFile } from "../db";
import { icon } from "../icons";
import { onPenSignal } from "../penbus";
import { Tracker, project, reducedMotion, rubberband, spring } from "../motion";
import { isScratch, normalizeStylus, scratchedIds, DEFAULT_STYLUS, type HoldTool, type PenCommand, type StylusPrefs } from "./stylus";

export type Tool = "pen" | "eraser" | "lasso" | "shape" | "text" | "sticker" | "sticky" | "check" | "hand" | "laser";
export interface Favorite { brush: BrushId; color: string; color2: string; size: number }

export interface Prefs {
  tool: Tool;
  brush: BrushId;
  color: string;
  color2: string;
  sizes: Partial<Record<BrushId, number>>;
  eraser: number;
  eraserMode: "stroke" | "pixel";
  shape: ShapeKind;
  shapeFill: boolean;
  snap: boolean;
  fingerDraws: boolean;
  stabilizer: number;
  holdSelect: boolean;
  /** Circle something and hold: "shape" cleans the loop into a shape (with a Select instead chip), "select" selects what it circles. */
  loopHold: "shape" | "select";
  holdLine: boolean;
  /** Toolbar: collapsed to a small pill, and its size. */
  barCollapsed: boolean;
  barSize: "s" | "m" | "l";
  /** A small square drawn with the pen becomes a checkbox. */
  squareCheck: boolean;
  curve: "soft" | "linear" | "firm";
  favorites: Favorite[];
  sticker: string;
  /** Color id of new sticky notes. */
  sticky: string;
  textSize: number;
  /** Page setup for new notebook pages and new sheets. */
  pageFormat: string;
  landscape: boolean;
  customMm: [number, number];
  pageTemplate: Template;
  flow: Flow;
  /** Pencil gestures, palm rejection and the quick tools ring. */
  stylus: StylusPrefs;
}

const PREF_KEY = "bobbywriter-ink";
const DEFAULTS: Prefs = {
  tool: "pen", brush: "fountain", color: "#14213d", color2: "#e93d82", sizes: {}, eraser: 22, eraserMode: "stroke",
  shape: "auto", shapeFill: false, snap: false, fingerDraws: false, stabilizer: 0.15, holdSelect: true, loopHold: "shape", holdLine: true, squareCheck: true,
  barCollapsed: false, barSize: "m",
  curve: "linear", favorites: [], sticker: "⭐", sticky: "yellow", textSize: 22,
  pageFormat: "a4", landscape: false, customMm: [210, 297], pageTemplate: "ruled", flow: "vertical",
  stylus: DEFAULT_STYLUS,
};
export const setupOf = (p: Pick<Prefs, "pageFormat" | "landscape" | "customMm" | "pageTemplate">): PageSetup =>
  ({ format: p.pageFormat, landscape: p.landscape, template: p.pageTemplate, custom: p.customMm });
export function savePrefs(patch: Partial<Prefs>) {
  localStorage.setItem(PREF_KEY, JSON.stringify({ ...loadPrefs(), ...patch }));
  dispatchEvent(new Event("bw-prefs"));
}
export const loadPrefs = (): Prefs => {
  try {
    const p: Prefs = { ...DEFAULTS, ...JSON.parse(localStorage.getItem(PREF_KEY) ?? "{}") };
    p.stylus = normalizeStylus(p.stylus);
    return p;
  } catch {
    return { ...DEFAULTS };
  }
};

interface Snapshot { strokes: Stroke[]; objects: PageObject[]; layers: Layer[]; sheets: Sheet[]; layout: InkDoc["layout"]; flow: Flow }
interface Sel { ids: Set<string>; box: Box; dx: number; dy: number; sc: number }
interface Ruler { cx: number; cy: number; a: number }
interface ZoomBox { x: number; y: number; w: number; h: number; lineX: number }

type DrawAction = {
  kind: "draw"; id: number; stroke: Stroke; screen: Pt[]; anchor: Pt; timer: number; held: boolean; snap: boolean;
  sx: number; sy: number; ruler: number | null; auto: boolean;
  /** Where the pen really is (world), drawn past the smoothed points so ink never trails the tip. */
  tip: number[];
  /** A loop turned into a shape: what it circled, for "Select instead". */
  inside?: Set<string>;
};
type Action =
  | DrawAction
  | { kind: "erase"; id: number; removed: Set<string>; work: Stroke[] | null }
  | { kind: "lasso"; id: number; poly: Pt[] }
  | { kind: "shape"; id: number; a: Pt; b: Pt }
  | { kind: "laser"; id: number }
  | { kind: "pan"; id: number; x0: number; y0: number; v0: InkDoc["view"]; axis: "" | "x" | "y" | "free"; tx: Tracker; ty: Tracker }
  | { kind: "pinch"; cx: number; cy: number; d: number; view: InkDoc["view"] }
  | { kind: "selmove"; id: number; lx: number; ly: number }
  | { kind: "selscale"; id: number; ox: number; oy: number; d0: number; sc0: number }
  | { kind: "rulermove"; id: number; lx: number; ly: number }
  | { kind: "rulerspin"; id: number }
  | { kind: "rulerrot"; a0: number; ang0: number; c0: Pt; r0: Pt }
  | { kind: "zbmove"; id: number; lx: number; ly: number }
  | { kind: "ring"; id: number }
  | { kind: "check"; id: number; obj: string; sx: number; sy: number; moved: number };

export const STICKERS = [
  "⭐", "❤️", "✅", "❌", "⚠️", "💡", "📌", "🔥", "👍", "👎", "😀", "😂", "😍", "🤔", "😎", "🥳", "🎉", "✨", "📅", "⏰",
  "📎", "✏️", "📚", "🧠", "🎯", "💰", "🚀", "🏆", "☕", "🌙", "☀️", "🌧️", "🍕", "🎵", "📷", "💬", "❓", "❗", "➡️",
  "⬅️", "⬆️", "⬇️", "1️⃣", "2️⃣", "3️⃣", "🇪🇬", "🇸🇦", "💪", "🏋️", "🧘", "💼", "📈", "🗓️", "🛒", "🏠",
];

let clipboard: { strokes: Stroke[]; objects: PageObject[] } = { strokes: [], objects: [] };
/** Set once any pen touches the page; with stylus.penOnly, single fingers then stop drawing. */
let penSeen = localStorage.getItem("bobbywriter-pen-seen") === "1";
function markPenSeen() {
  if (penSeen) return;
  penSeen = true;
  localStorage.setItem("bobbywriter-pen-seen", "1");
}
const HIGHLIGHT = "#ffd43b";

const uid = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
const clamp = (v: number, a: number, b: number) => Math.min(b, Math.max(a, v));
const RULER_W = 72;
/** A straight line as evenly spaced points, so pressure-shaped inks draw it at an even width. */
function lineAt(x0: number, y0: number, x1: number, y1: number, step: number): number[] {
  const n = Math.max(1, Math.ceil(Math.hypot(x1 - x0, y1 - y0) / Math.max(step, 0.5)));
  const out: number[] = [];
  for (let k = 0; k <= n; k++) out.push(x0 + ((x1 - x0) * k) / n, y0 + ((y1 - y0) * k) / n, 0.5);
  return out;
}
const STRIP_H = 190;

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
  private strip: HTMLElement;
  private stripCanvas: HTMLCanvasElement;
  private ro: ResizeObserver;
  private R = { x: 0, y: 0, s: 1 };
  private hist: Snapshot[];
  private hi = 0;
  private ptrs = new Map<number, { type: string; x: number; y: number; sx: number; sy: number; t0: number; size: number }>();
  /** Touches written off as a resting palm; their later moves are ignored. */
  private rejected = new Set<number>();
  /** Where a one-finger pan started, so a palm that landed just before the pen can be undone. */
  private panStart: { id: number; t: number; view: InkDoc["view"] } | null = null;
  private ring: HTMLElement;
  private ringItems: { label: string; run: () => void }[] = [];
  private ringHot = -1;
  private ringAt = { x: 0, y: 0 };
  private prevTool: Tool = "eraser";
  private prevPen: { brush: BrushId; color: string } | null = null;
  private offPen: () => void;
  private offPrefs: () => void;
  private action: Action | null = null;
  private zAction: { id: number; stroke: Stroke } | null = null;
  private sel: Sel | null = null;
  private hover: { x: number; y: number } | null = null;
  private hidden = new Set<string>();
  private trail: { x: number; y: number; t: number }[] = [];
  private lastPen = 0;
  private penDown = false;
  private space = false;
  /** Tool held by a pen button or a resting finger, active until the pen lifts. */
  private hold: HoldTool | null = null;
  private tap: { t: number; maxN: number; moved: number; s0: number } | null = null;
  private baseQueued = false;
  private overQueued = false;
  private settle = 0;
  private saveTimer = 0;
  private dirty = false;
  private toastTimer = 0;
  private offKeys: () => void;
  private offImages: () => void;
  private ruler: Ruler | null = null;
  private zb: ZoomBox | null = null;
  private editing: { obj: PageObject; isNew: boolean; ta: HTMLTextAreaElement } | null = null;
  private replay: { from: number; t: number | null } | null = null;
  private lockToastAt = 0;
  /** Base canvas overscan (CSS px) on every side, so panning shows ink that is already drawn. */
  private M = 0;
  private viewQueued = false;
  private flingStop: (() => void) | null = null;
  private prevColor: string | null = null;
  private hoverBtn: { touched: boolean } | null = null;
  private chip: HTMLElement;
  private chipTimer = 0;

  /** With two pages side by side, the one last touched gets keys and pencil gestures. */
  static focused: InkEditor | null = null;
  private get primary() { const f = InkEditor.focused; return !f || f === this || !f.el.isConnected; }
  /** Recording time spans on this page ([start, end] ms), for "Play from here". */
  audioSpans: [number, number][] = [];

  constructor(host: HTMLElement, doc: InkDoc, private onChange: (d: InkDoc) => void) {
    this.doc = doc;
    this.prefs = loadPrefs();
    this.hist = [this.snap()];
    host.innerHTML = "";
    this.el = document.createElement("div");
    this.el.className = "ink";
    this.el.innerHTML = `<div class="ink-stage"><canvas class="ink-base"></canvas><canvas class="ink-over"></canvas></div>
      <div class="ink-zoom" hidden><canvas></canvas><div class="zb-btns">
        <button data-zb="left" title="Move left">${icon("left")}</button><button data-zb="right" title="Move right">${icon("right")}</button>
        <button data-zb="newline" title="Next line">${icon("enter")}</button><button data-zb="close" title="Close zoom box">${icon("close")}</button></div></div>
      <div class="ink-selbar" hidden></div><div class="ink-ring" hidden></div><div class="ink-toast" hidden></div><button class="ink-chip" hidden></button>`;
    host.appendChild(this.el);
    InkEditor.focused = this;
    this.el.addEventListener("pointerdown", () => { InkEditor.focused = this; }, true);
    this.stage = this.el.querySelector(".ink-stage")!;
    this.base = this.el.querySelector(".ink-base")!;
    this.over = this.el.querySelector(".ink-over")!;
    this.selbar = this.el.querySelector(".ink-selbar")!;
    this.ring = this.el.querySelector(".ink-ring")!;
    this.chip = this.el.querySelector(".ink-chip")!;
    this.chip.addEventListener("pointerdown", (e) => e.stopPropagation());
    this.ring.addEventListener("pointerdown", (e) => e.stopPropagation());
    this.ring.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest<HTMLElement>("[data-ring]");
      if (b) this.runRing(+b.dataset.ring!);
    });
    this.strip = this.el.querySelector(".ink-zoom")!;
    this.stripCanvas = this.strip.querySelector("canvas")!;
    this.bctx = this.base.getContext("2d")!;
    // Low-latency canvas: ink reaches the screen without waiting on the compositor.
    this.octx = (this.over.getContext("2d", { desynchronized: true }) ?? this.over.getContext("2d"))!;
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
    this.bindStrip();

    const key = (e: KeyboardEvent) => { if (this.primary) this.key(e); };
    const keyUp = (e: KeyboardEvent) => { if (e.code === "Space") this.space = false; };
    addEventListener("keydown", key);
    addEventListener("keyup", keyUp);
    this.offKeys = () => { removeEventListener("keydown", key); removeEventListener("keyup", keyUp); };
    this.offImages = onImagesReady(() => { this.queueBase(); this.renderStrip(); });
    this.offPen = onPenSignal((s) => {
      if (!s.down || !this.el.isConnected || !this.primary) return;
      const b = this.prefs.stylus.bindings.find((x) => x.signal === s.signal);
      if (b && b.cmd !== "none") this.runCommand(b.cmd);
    });
    const prefsChanged = () => { this.prefs.stylus = loadPrefs().stylus; };
    addEventListener("bw-prefs", prefsChanged);
    this.offPrefs = () => removeEventListener("bw-prefs", prefsChanged);

    this.ro = new ResizeObserver(() => this.resize());
    this.ro.observe(this.stage);
    this.resize();
    this.applyBackground();
    this.bar.sync();
  }

  destroy() {
    if (InkEditor.focused === this) InkEditor.focused = null;
    this.finishText();
    this.offKeys();
    this.offImages();
    this.offPen();
    this.offPrefs();
    this.ro.disconnect();
    clearTimeout(this.saveTimer);
    if (this.dirty) this.onChange(this.doc);
  }

  /* ================= public API (toolbar, app) ================= */
  get document() { return this.doc; }
  get view() { return this.doc.view; }
  get bg() { return this.doc.bg; }
  get paper() { return this.doc.paper; }
  get layout() { return this.doc.layout; }
  get flow(): Flow { return this.doc.flow ?? "vertical"; }
  get locked() { return this.doc.locked; }
  get layers() { return this.doc.layers; }
  get activeLayer() { return this.doc.activeLayer; }
  get sheets() { return this.doc.sheets; }
  get canUndo() { return this.hi > 0; }
  get canRedo() { return this.hi < this.hist.length - 1; }
  get hasSelection() { return !!this.sel; }
  get clipboardSize() { return clipboard.strokes.length + clipboard.objects.length; }
  get rulerOn() { return !!this.ruler; }
  get zoomOn() { return !!this.zb; }
  get size() { return this.prefs.sizes[this.prefs.brush] ?? brushDef(this.prefs.brush).size; }

  setPref<K extends keyof Prefs>(k: K, v: Prefs[K]) {
    if (k === "color" && v !== this.prefs.color) this.prevColor = this.prefs.color;
    this.prefs[k] = v;
    localStorage.setItem(PREF_KEY, JSON.stringify(this.prefs));
    if (k === "stylus") dispatchEvent(new Event("bw-prefs"));
    this.bar.sync();
    this.queueOver();
  }
  setSize(v: number) { this.setPref("sizes", { ...this.prefs.sizes, [this.prefs.brush]: v }); }
  setTool(t: Tool) {
    if (t !== this.prefs.tool) this.prevTool = this.prefs.tool;
    if (t !== "lasso") this.deselect();
    this.finishText();
    this.setPref("tool", t);
  }
  setBg(bg: InkDoc["bg"]) { this.doc.bg = bg; this.applyBackground(); this.touched(); }
  setPaper(p: InkDoc["paper"]) { this.doc.paper = p; this.applyBackground(); this.queueBase(); this.renderStrip(); this.touched(); }
  setLocked(v: boolean) { this.doc.locked = v; this.deselect(); this.touched(); this.bar.sync(); this.toast(v ? "Page locked" : "Page unlocked"); }

  addFavorite() {
    const p = this.prefs;
    const fav: Favorite = { brush: p.brush, color: p.color, color2: p.color2, size: this.size };
    if (p.favorites.some((f) => JSON.stringify(f) === JSON.stringify(fav))) return this.toast("Already a favorite");
    this.setPref("favorites", [...p.favorites, fav].slice(-8));
  }
  useFavorite(i: number) {
    const f = this.prefs.favorites[i];
    if (!f) return;
    this.prefs.brush = f.brush; this.prefs.color = f.color; this.prefs.color2 = f.color2;
    this.prefs.sizes = { ...this.prefs.sizes, [f.brush]: f.size };
    this.setTool("pen");
  }
  removeFavorite(i: number) { this.setPref("favorites", this.prefs.favorites.filter((_, k) => k !== i)); }

  /** Highlighter on (remembering the pen) or back to the pen it replaced. */
  toggleHighlighter() {
    const p = this.prefs;
    if (p.brush === "highlighter" && p.tool === "pen") {
      const back = this.prevPen ?? { brush: "fountain" as BrushId, color: "#14213d" };
      p.brush = back.brush; p.color = back.color;
      this.prevPen = null;
      this.setTool("pen");
      this.toast("Pen");
      return;
    }
    if (p.brush !== "highlighter") this.prevPen = { brush: p.brush, color: p.color };
    p.brush = "highlighter";
    if (!/^#(ff|fe|fd|fc)/i.test(p.color)) p.color = HIGHLIGHT;
    this.setTool("pen");
    this.toast("Highlighter");
  }

  /** Run a pencil command (from a learned gesture, the ring or a key). */
  runCommand(c: PenCommand) {
    const p = this.prefs;
    const say = (t: Tool) => this.toast(({ pen: "Pen", eraser: "Eraser", lasso: "Lasso", shape: "Shapes", text: "Text", sticker: "Stickers", hand: "Pan", laser: "Laser" } as Record<Tool, string>)[t]);
    switch (c) {
      case "toggleEraser": { const t = p.tool === "eraser" ? (this.prevTool === "eraser" ? "pen" : this.prevTool) : "eraser"; this.setTool(t); say(t); break; }
      case "prevTool": { const t = this.prevTool === p.tool ? "pen" : this.prevTool; this.setTool(t); say(t); break; }
      case "lasso": this.setTool("lasso"); say("lasso"); break;
      case "hand": this.setTool("hand"); say("hand"); break;
      case "laser": this.setTool("laser"); say("laser"); break;
      case "highlighter": this.toggleHighlighter(); break;
      case "undo": this.undo(); this.toast("Undo"); break;
      case "redo": this.redo(); this.toast("Redo"); break;
      case "nextFav": {
        if (!p.favorites.length) { this.toast("Save a favorite pen first (the star)"); break; }
        const cur = p.favorites.findIndex((f) => f.brush === p.brush && f.color === p.color);
        this.useFavorite((cur + 1) % p.favorites.length);
        this.toast(`Favorite ${((cur + 1) % p.favorites.length) + 1}`);
        break;
      }
      case "ring": {
        const h = this.hover ?? { x: this.stage.clientWidth / 2, y: this.stage.clientHeight / 2 };
        this.openRing(h.x, h.y);
        break;
      }
      case "pen": if (p.brush === "highlighter") this.toggleHighlighter(); else { this.setTool("pen"); say("pen"); } break;
      case "shapes": this.setTool("shape"); this.toast("Shapes"); break;
      case "text": this.setTool("text"); say("text"); break;
      case "sticky": this.setTool("sticky"); this.toast("Sticky note"); break;
      case "colorSwap": {
        if (!this.prevColor) { this.toast("Pick another color first"); break; }
        this.setPref("color", this.prevColor);
        this.toast("Last color");
        break;
      }
      case "sizeUp": case "sizeDown": {
        const b = brushDef(p.brush);
        const v = clamp(+(this.size * (c === "sizeUp" ? 1.25 : 0.8)).toFixed(1), b.min, b.max);
        this.setSize(v);
        this.toast(`Size ${v}`);
        break;
      }
      case "ruler": this.toggleRuler(); break;
      case "zoomBox": this.toggleZoom(); break;
      case "toolbar": this.bar.toggleCollapsed(); break;
      case "fullscreen": this.el.dispatchEvent(new CustomEvent("ink-fullscreen", { bubbles: true })); break;
      case "none": break;
    }
  }

  /* ----- quick tools ring ----- */
  private openRing(x: number, y: number) {
    const p = this.prefs;
    const items: { ic: string; label: string; run: () => void; color?: string; on?: boolean }[] = [
      { ic: "undo", label: "Undo", run: () => this.undo() },
      { ic: "redo", label: "Redo", run: () => this.redo() },
      { ic: "eraser", label: "Eraser", run: () => this.setTool("eraser"), on: p.tool === "eraser" },
      { ic: "lasso", label: "Lasso", run: () => this.setTool("lasso"), on: p.tool === "lasso" },
      { ic: "highlighter", label: "Highlighter", run: () => this.toggleHighlighter(), on: p.tool === "pen" && p.brush === "highlighter" },
      { ic: "shapes", label: "Shapes", run: () => this.setTool("shape"), on: p.tool === "shape" },
      { ic: "text", label: "Text", run: () => this.setTool("text"), on: p.tool === "text" },
      { ic: "swap", label: "Previous tool", run: () => this.runCommand("prevTool") },
    ];
    if (this.prevColor) items.push({ ic: "", label: "Last color", color: this.prevColor, run: () => this.runCommand("colorSwap") });
    p.favorites.slice(0, 2).forEach((f, i) => items.push({ ic: "", label: `${brushDef(f.brush).name}`, color: f.color, run: () => this.useFavorite(i) }));
    if (p.tool !== "pen" || p.brush === "highlighter") items.splice(2, 0, { ic: "pen", label: "Pen", run: () => { if (p.brush === "highlighter") this.toggleHighlighter(); else this.setTool("pen"); } });
    this.ringItems = items;
    this.ringHot = -1;
    const R0 = 86, n = items.length;
    const w = this.stage.clientWidth, h = this.stage.clientHeight;
    const cx = clamp(x, R0 + 26, w - R0 - 26), cy = clamp(y, R0 + 26, h - R0 - 26);
    this.ringAt = { x: cx, y: cy };
    this.ring.style.left = `${cx}px`; this.ring.style.top = `${cy}px`;
    this.ring.innerHTML = `<div class="ring-disc"></div><div class="ring-hub"><span class="ring-label">Quick tools</span></div>` + items.map((it, i) => {
      const a = -Math.PI / 2 + (i / n) * Math.PI * 2;
      const inner = it.color ? `<i style="background:${it.color}"></i>` : icon(it.ic, 20);
      return `<button data-ring="${i}" title="${it.label}" aria-label="${it.label}" class="${it.on ? "on" : ""}" style="left:${Math.cos(a) * R0}px;top:${Math.sin(a) * R0}px;animation-delay:${i * 14}ms">${inner}</button>`;
    }).join("");
    this.ring.querySelector(".ring-hub")!.addEventListener("click", () => this.closeRing());
    this.ring.hidden = false;
    navigator.vibrate?.(12);
  }
  private ringPick(x: number, y: number) {
    const dx = x - this.ringAt.x, dy = y - this.ringAt.y;
    let hot = -1;
    if (Math.hypot(dx, dy) > 36) {
      const n = this.ringItems.length;
      const a = Math.atan2(dy, dx) + Math.PI / 2;
      hot = ((Math.round((a / (Math.PI * 2)) * n) % n) + n) % n;
    }
    if (hot === this.ringHot) return;
    this.ringHot = hot;
    this.ring.querySelectorAll<HTMLElement>("[data-ring]").forEach((b) => b.classList.toggle("hot", +b.dataset.ring! === hot));
    const lbl = this.ring.querySelector<HTMLElement>(".ring-label");
    if (lbl) lbl.textContent = hot >= 0 ? this.ringItems[hot].label : "Quick tools";
    if (hot >= 0) navigator.vibrate?.(4);
  }
  private runRing(i: number) {
    const it = this.ringItems[i];
    this.closeRing();
    it?.run();
  }
  private closeRing() {
    this.ring.hidden = true;
    this.ring.innerHTML = "";
    this.ringItems = [];
  }
  get ringOpen() { return !this.ring.hidden; }

  undo() {
    if (!this.canUndo) return;
    this.finishText(); this.deselect();
    this.restore(this.hist[--this.hi]);
  }
  redo() {
    if (!this.canRedo) return;
    this.finishText(); this.deselect();
    this.restore(this.hist[++this.hi]);
  }
  clearPage() { this.deselect(); this.commit({ strokes: [], objects: [] }); }

  fit() {
    const v = this.stage.clientWidth, h = this.stage.clientHeight;
    let box: Box | null;
    if (this.doc.layout === "paged") {
      const r = sheetRects(this.doc)[this.currentSheet()];
      box = r ? { x0: r.x, y0: r.y, x1: r.x + r.w, y1: r.y + r.h } : null;
    } else if (this.doc.layout === "endless") {
      const r = sheetRects(this.doc)[0];
      const c = contentBox(this.doc);
      box = r ? { x0: r.x, y0: 0, x1: r.x + r.w, y1: Math.max(c?.y1 ?? 0, Math.min(r.h, r.sheet.unit ?? r.h)) } : null;
    } else box = contentBox(this.doc);
    if (!box) return this.resetView();
    const s = clamp(Math.min((v - 60) / (box.x1 - box.x0 || 1), (h - 150) / (box.y1 - box.y0 || 1)), 0.08, 3);
    this.setView({ s, x: (v - (box.x1 - box.x0) * s) / 2 - box.x0 * s, y: 30 - box.y0 * s });
  }
  resetView() {
    if (hasSheets(this.doc)) {
      const w = this.stage.clientWidth, h = this.stage.clientHeight;
      const r = sheetRects(this.doc)[0];
      if (!r) return this.setView({ x: 40, y: 40, s: 1 });
      if (this.flow === "horizontal" && this.doc.layout === "paged") {
        const s = clamp(Math.min((w - 60) / r.w, (h - 150) / r.h), 0.1, 1.5);
        return this.setView({ s, x: (w - r.w * s) / 2 - r.x * s, y: 30 });
      }
      const s = clamp((w - 60) / r.w, 0.1, 1.5);
      return this.setView({ s, x: w / 2, y: 30 });
    }
    this.setView({ x: 40, y: 40, s: 1 });
  }
  zoomBy(f: number) { this.zoomAt(this.stage.clientWidth / 2, this.stage.clientHeight / 2, f); }

  async exportPng() {
    const box = this.selectionBox() ?? contentBox(this.doc);
    if (!box) return this.toast("Nothing to export yet");
    await preloadImages(blobIds(this.doc));
    const m = 40, sc = 2;
    const w = Math.min(Math.ceil((box.x1 - box.x0 + m * 2) * sc), 8000), h = Math.min(Math.ceil((box.y1 - box.y0 + m * 2) * sc), 8000);
    const c = renderToCanvas(this.doc, w, h, m * sc, sc, box);
    c.toBlob((b) => b && saveBlob("bobbywriter-page.png", b));
  }
  async exportPdf() {
    this.toast("Making PDF…");
    const pages = await inkPages(this.doc);
    if (!pages.length) return this.toast("Nothing to export yet");
    await saveBlob(this.fileTitle ? fileName(this.fileTitle, "pdf") : "bobbywriter-page.pdf", buildPdf(pages));
  }
  /** Name used for exported files (the page title). */
  fileTitle = "";

  paste() {
    if (!this.clipboardSize) return this.toast("Clipboard is empty");
    const boxes = [...clipboard.strokes.map(strokeBox), ...clipboard.objects.map(objBox)];
    const box = boxes.reduce(unionBox);
    const c = this.world(this.stage.clientWidth / 2, this.stage.clientHeight / 2);
    const dx = c.x - (box.x0 + box.x1) / 2, dy = c.y - (box.y0 + box.y1) / 2;
    const layer = this.doc.activeLayer;
    const strokes = clipboard.strokes.map((s) => ({ ...this.xform(s, 0, 0, dx, dy, 1, true), layer }));
    const objects = clipboard.objects.map((o) => ({ ...this.xformObj(o, 0, 0, dx, dy, 1, true), layer }));
    this.deselect();
    this.commit({ strokes: [...this.doc.strokes, ...strokes], objects: [...this.doc.objects, ...objects] });
    this.selectIds(new Set([...strokes, ...objects].map((s) => s.id)));
    this.setPref("tool", "lasso");
  }
  toast(msg: string) {
    const t = this.el.querySelector<HTMLElement>(".ink-toast")!;
    t.textContent = msg;
    t.hidden = false;
    clearTimeout(this.toastTimer);
    this.toastTimer = window.setTimeout(() => (t.hidden = true), 1800);
  }

  /* ----- objects ----- */
  async insertImage(file: Blob) {
    const id = await storeFile(file);
    const bmp = await createImageBitmap(file);
    const maxW = Math.min(520, (this.stage.clientWidth * 0.6) / this.doc.view.s);
    const sc = Math.min(1, maxW / bmp.width);
    const w = bmp.width * sc, h = bmp.height * sc;
    const c = this.world(this.stage.clientWidth / 2, this.stage.clientHeight / 2);
    const o: PageObject = { id: uid(), kind: "image", x: c.x - w / 2, y: c.y - h / 2, w, h, blob: id, layer: this.doc.activeLayer, t: Date.now() };
    this.deselect();
    this.commit({ objects: [...this.doc.objects, o] });
    this.selectIds(new Set([o.id]));
    this.setPref("tool", "lasso");
  }
  insertText(text: string) {
    const box = this.selectionBox();
    const at = box ? { x: box.x0, y: box.y1 + 16 } : this.world(this.stage.clientWidth * 0.2, this.stage.clientHeight * 0.3);
    const f = this.prefs.textSize;
    const o: PageObject = { id: uid(), kind: "text", x: at.x, y: at.y, w: 420, h: f * 1.35, font: f, color: this.prefs.color, text, layer: this.doc.activeLayer, t: Date.now() };
    o.h = this.measureText(o);
    this.deselect();
    this.commit({ objects: [...this.doc.objects, o] });
  }

  /* ----- layers ----- */
  addLayer() {
    const l: Layer = { id: uid(), name: `Layer ${this.doc.layers.length + 1}`, visible: true, locked: false };
    this.doc.activeLayer = l.id;
    this.commit({ layers: [...this.doc.layers, l] });
  }
  updateLayer(id: string, patch: Partial<Layer>) {
    this.commit({ layers: this.doc.layers.map((l) => (l.id === id ? { ...l, ...patch } : l)) });
    if (patch.locked || patch.visible === false) this.deselect();
  }
  moveLayer(id: string, dir: -1 | 1) {
    const ls = this.doc.layers.slice();
    const i = ls.findIndex((l) => l.id === id), j = i + dir;
    if (i < 0 || j < 0 || j >= ls.length) return;
    [ls[i], ls[j]] = [ls[j], ls[i]];
    this.commit({ layers: ls });
  }
  deleteLayer(id: string) {
    if (this.doc.layers.length < 2) return this.toast("A page needs one layer");
    const layers = this.doc.layers.filter((l) => l.id !== id);
    if (this.doc.activeLayer === id) this.doc.activeLayer = layers[layers.length - 1].id;
    this.deselect();
    this.commit({
      layers,
      strokes: this.doc.strokes.filter((s) => layerOf(this.doc, s) !== id),
      objects: this.doc.objects.filter((o) => layerOf(this.doc, o) !== id),
    });
  }
  setActiveLayer(id: string) { this.doc.activeLayer = id; this.touched(); this.bar.sync(); }
  moveSelectionToLayer(id: string) {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    this.commit({
      strokes: this.doc.strokes.map((s) => (ids.has(s.id) ? { ...s, layer: id } : s)),
      objects: this.doc.objects.map((o) => (ids.has(o.id) ? { ...o, layer: id } : o)),
    });
  }

  /* ----- sheets (paged and endless) ----- */
  currentSheet(): number {
    const v = this.doc.view;
    const rs = sheetRects(this.doc);
    const side = this.doc.layout === "paged" && this.flow === "horizontal";
    const c = side ? (this.stage.clientWidth / 2 - v.x) / v.s : (this.stage.clientHeight / 2 - v.y) / v.s;
    let best = 0;
    rs.forEach((r, i) => { if (c >= (side ? r.x : r.y) - SHEET_GAP / 2) best = i; });
    return best;
  }
  jumpToSheet(i: number) {
    const r = sheetRects(this.doc)[i];
    if (!r) return;
    const v = this.doc.view;
    if (this.doc.layout === "paged" && this.flow === "horizontal") this.setView({ ...v, x: (this.stage.clientWidth - r.w * v.s) / 2 - r.x * v.s, y: 30 - r.y * v.s });
    else this.setView({ ...v, y: 30 - r.y * v.s });
  }
  /** The setup new sheets get: the prefs, or the given sheet's own format. */
  private setupFor(ref?: Sheet): PageSetup {
    const p = this.prefs;
    return ref?.format && !ref.pdf
      ? { format: ref.format, landscape: !!ref.landscape, template: ref.template, custom: p.customMm }
      : { format: p.pageFormat, landscape: p.landscape, template: ref?.template ?? p.pageTemplate, custom: p.customMm };
  }
  setLayout(layout: InkDoc["layout"]) {
    if (layout === this.doc.layout) return;
    const from = this.doc.layout;
    const first = this.doc.sheets[0];
    let sheets = this.doc.sheets;
    let strokes = this.doc.strokes, objects = this.doc.objects;
    if (layout === "endless") {
      const col = sheetFrom(first?.pdf ? this.setupFor() : this.setupFor(first), true);
      sheets = [col];
      // Paged to endless: stack every page's content into the column, in page order.
      if (from === "paged" && this.doc.sheets.length) {
        const moved = this.moveContent(sheetRects(this.doc), (k) => {
          const before = sheetRects(this.doc).slice(0, k).reduce((a, r) => a + r.h, 0);
          return { x: -col.w / 2, y: before };
        });
        strokes = moved.strokes; objects = moved.objects;
      }
    } else if (layout === "paged" && (from === "endless" || !sheets.length)) {
      sheets = [sheetFrom(this.setupFor(from === "endless" ? first : undefined))];
      if (from === "endless" && first) {
        // Endless to pages: cut the column into page-sized sheets.
        const unit = first.unit ?? first.h;
        const n = Math.max(1, Math.ceil((contentBox(this.doc)?.y1 ?? 0) / unit));
        sheets = Array.from({ length: n }, () => sheetFrom(this.setupFor(first)));
        const target = sheetRects({ layout: "paged", flow: this.flow, sheets });
        const pageOf = (b: Box) => clamp(Math.floor(((b.y0 + b.y1) / 2) / unit), 0, n - 1);
        strokes = strokes.map((st) => { const k = pageOf(strokeBox(st)); const t = target[k]; return this.xform(st, 0, 0, t.x - (-first.w / 2), t.y - k * unit, 1); });
        objects = objects.map((o) => { const k = pageOf(objBox(o)); const t = target[k]; return this.xformObj(o, 0, 0, t.x - (-first.w / 2), t.y - k * unit, 1); });
      }
    }
    this.deselect();
    this.commit({ layout, sheets, strokes, objects });
    this.applyBackground();
    this.resetView();
  }
  /** Move every item that sits on a sheet so the sheet's top-left lands at `to(k)`. Items off all sheets stay put. */
  private moveContent(before: ReturnType<typeof sheetRects>, to: (k: number) => { x: number; y: number } | null, src?: { strokes: Stroke[]; objects: PageObject[] }) {
    const s = src ?? { strokes: this.doc.strokes, objects: this.doc.objects };
    const by = (b: Box) => {
      const k = sheetIndexAt(this.doc, before, b);
      const t = k < 0 ? null : to(k);
      return t ? { dx: t.x - before[k].x, dy: t.y - before[k].y } : null;
    };
    return {
      strokes: s.strokes.map((st) => { const m = by(strokeBox(st)); return m && (m.dx || m.dy) ? this.xform(st, 0, 0, m.dx, m.dy, 1) : st; }),
      objects: s.objects.map((o) => { const m = by(objBox(o)); return m && (m.dx || m.dy) ? this.xformObj(o, 0, 0, m.dx, m.dy, 1) : o; }),
    };
  }
  /** Change sheets or flow and carry each sheet's content along. `map` gives each old sheet's new index (-1 drops it). */
  private reflow(next: { sheets: Sheet[]; flow?: Flow }, map: (k: number) => number = (k) => k, src?: { strokes: Stroke[]; objects: PageObject[] }) {
    const before = sheetRects(this.doc);
    const after = sheetRects({ layout: this.doc.layout, flow: next.flow ?? this.flow, sheets: next.sheets });
    const moved = this.moveContent(before, (k) => { const j = map(k); return j < 0 || !after[j] ? null : { x: after[j].x, y: after[j].y }; }, src);
    this.deselect();
    this.commit({ ...next, ...moved });
  }
  addSheet(after: number, template?: Template) {
    const ref = this.doc.sheets[after] ?? this.doc.sheets[this.doc.sheets.length - 1];
    const setup = this.setupFor();
    const sheet = sheetFrom({ ...setup, template: template ?? ref?.template ?? setup.template });
    const sheets = this.doc.sheets.slice();
    sheets.splice(after + 1, 0, sheet);
    this.reflow({ sheets }, (k) => (k > after ? k + 1 : k));
    this.jumpToSheet(after + 1);
  }
  addSheets(list: Sheet[]) {
    this.commit({ sheets: [...this.doc.sheets, ...list] });
  }
  setSheetTemplate(i: number, template: Template) {
    this.commit({ sheets: this.doc.sheets.map((s, k) => (k === i ? { ...s, template } : s)) });
  }
  /** Give one sheet (or every sheet, i = -1) a new format. PDF pages keep their size. The endless column keeps its length. */
  setSheetFormat(i: number, format: string, landscape: boolean) {
    const { w, h } = sizeFor(format, landscape, this.prefs.customMm);
    const sheets = this.doc.sheets.map((s, k) => {
      if ((i >= 0 && k !== i) || s.pdf) return s;
      if (this.doc.layout === "endless") return { ...s, w, unit: h, format, landscape };
      return { ...s, w, h, format, landscape };
    });
    if (this.doc.layout === "endless") {
      // The column stays centered on x = 0, so content stays centered when it gets wider or narrower.
      return this.commit({ sheets: fitEndless(this.doc, sheets) });
    }
    this.reflow({ sheets });
  }
  setFlow(flow: Flow) {
    if (flow === this.flow) return;
    this.setPref("flow", flow);
    this.reflow({ sheets: this.doc.sheets, flow });
    this.resetView();
  }
  deleteSheet(i: number) {
    if (this.doc.sheets.length < 2) return this.toast("A notebook page needs one sheet");
    const rects = sheetRects(this.doc);
    const on = (b: Box) => sheetIndexAt(this.doc, rects, b) === i;
    const strokes = this.doc.strokes.filter((s) => !on(strokeBox(s)));
    const objects = this.doc.objects.filter((o) => !on(objBox(o)));
    this.reflow({ sheets: this.doc.sheets.filter((_, k) => k !== i) }, (k) => (k === i ? -1 : k > i ? k - 1 : k), { strokes, objects });
  }
  moveSheet(i: number, dir: -1 | 1) {
    const j = i + dir;
    if (j < 0 || j >= this.doc.sheets.length) return;
    const sheets = this.doc.sheets.slice();
    [sheets[i], sheets[j]] = [sheets[j], sheets[i]];
    this.reflow({ sheets }, (k) => (k === i ? j : k === j ? i : k));
  }
  sheetThumb(i: number, w: number, h: number): HTMLCanvasElement {
    const r = sheetRects(this.doc)[i];
    return renderToCanvas(this.doc, w, h, 0, 1, { x0: r.x, y0: r.y, x1: r.x + r.w, y1: r.y + r.h });
  }

  /* ----- ruler and zoom box ----- */
  toggleRuler() {
    this.ruler = this.ruler ? null : { cx: this.stage.clientWidth / 2, cy: this.stage.clientHeight * 0.45, a: 0 };
    this.queueOver();
    this.bar.sync();
  }
  toggleZoom() {
    if (this.zb) {
      this.zb = null;
      this.strip.hidden = true;
      this.el.classList.remove("zooming");
    } else {
      const sw = this.stage.clientWidth - 20;
      const v = this.doc.view;
      // The box covers a third of the screen width, so the strip shows it about 3x larger.
      const tl = this.world(this.stage.clientWidth * 0.08, this.stage.clientHeight * 0.25);
      const ww = sw / 3 / v.s;
      this.zb = { x: tl.x, y: tl.y, w: ww, h: (STRIP_H * ww) / sw, lineX: tl.x };
      this.strip.hidden = false;
      this.el.classList.add("zooming");
      this.sizeStrip();
    }
    this.queueOver();
    this.bar.sync();
  }

  /* ----- audio replay and OCR ----- */
  setReplay(from: number | null, t: number | null) {
    this.replay = from == null ? null : { from, t };
    this.queueBase();
  }
  /** What to recognize: the selection if there is one, else the current sheet or all content. */
  ocrSource(): { canvas: HTMLCanvasElement; strokes: Stroke[] } | null {
    let box = this.selectionBox();
    if (!box && this.doc.layout === "paged") {
      const r = sheetRects(this.doc)[this.currentSheet()];
      box = { x0: r.x, y0: r.y, x1: r.x + r.w, y1: r.y + r.h };
    }
    box ??= contentBox(this.doc);
    if (!box) return null;
    const pad = 16;
    const region = { x0: box.x0 - pad, y0: box.y0 - pad, x1: box.x1 + pad, y1: box.y1 + pad };
    const w = region.x1 - region.x0, h = region.y1 - region.y0;
    const sc = clamp(1600 / Math.max(w, h), 1, 3);
    const canvas = renderToCanvas({ ...this.doc, paper: "white", layout: this.doc.layout }, Math.round(w * sc), Math.round(h * sc), 0, sc, region);
    const strokes = this.doc.strokes.filter((s) => (this.sel ? this.sel.ids.has(s.id) : boxesOverlap(strokeBox(s), region)));
    return { canvas, strokes };
  }

  /* ================= view ================= */
  /**
   * Scroll limits for sheet layouts. Vertical pages: the column stays
   * centered while it fits the width (so a one-finger scroll only goes up and
   * down) and can't be thrown off screen. The infinite canvas has none.
   */
  private bounds(s: number): { x: [number, number]; y: [number, number] } | null {
    if (!hasSheets(this.doc)) return null;
    const rs = sheetRects(this.doc);
    if (!rs.length) return null;
    const W = this.stage.clientWidth, H = this.stage.clientHeight;
    let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
    for (const r of rs) { x0 = Math.min(x0, r.x); y0 = Math.min(y0, r.y); x1 = Math.max(x1, r.x + r.w); y1 = Math.max(y1, r.y + r.h); }
    const side = this.doc.layout === "paged" && this.flow === "horizontal";
    const pad = 24;
    const axis = (lo: number, hi: number, dim: number, head: number, tail: number): [number, number] => {
      const len = (hi - lo) * s;
      if (len + 2 * pad <= dim) { const c = (dim - len) / 2 - lo * s; return [c, c]; }
      return [Math.min(dim - tail - hi * s, head - lo * s), head - lo * s];
    };
    return side
      ? { x: axis(x0, x1, W, 30, 30), y: axis(y0, y1, H, 30, 120) }
      : { x: axis(x0, x1, W, pad, pad), y: axis(y0, y1, H, 30, Math.round(H * 0.4)) };
  }
  private clampView(v: InkDoc["view"]): InkDoc["view"] {
    const b = this.bounds(v.s);
    return b ? { s: v.s, x: clamp(v.x, b.x[0], b.x[1]), y: clamp(v.y, b.y[0], b.y[1]) } : v;
  }
  /** Like clampView, but past an edge the page follows with growing resistance (a pinned axis stays pinned). */
  private softView(v: InkDoc["view"]): InkDoc["view"] {
    const b = this.bounds(v.s);
    if (!b) return v;
    const soft = (x: number, [lo, hi]: [number, number], dim: number) =>
      lo === hi ? lo : x < lo ? lo + rubberband(x - lo, dim) : x > hi ? hi + rubberband(x - hi, dim) : x;
    return { s: v.s, x: soft(v.x, b.x, this.stage.clientWidth), y: soft(v.y, b.y, this.stage.clientHeight) };
  }
  private setView(v: InkDoc["view"], hard = true) {
    this.doc.view = hard ? this.clampView(v) : v;
    // One screen update per frame, however many pointer events arrive.
    if (!this.viewQueued) {
      this.viewQueued = true;
      requestAnimationFrame(() => { this.viewQueued = false; this.deferRender(); });
    }
    this.touched();
  }
  private stopFling() { this.flingStop?.(); this.flingStop = null; }
  /** A released scroll keeps its momentum, then settles inside the limits. */
  private fling(vx: number, vy: number, axis: string) {
    this.stopFling();
    if (axis === "y") vx = 0; else if (axis === "x") vy = 0;
    const v = this.doc.view;
    const fast = Math.hypot(vx, vy) > 160;
    const goal = this.clampView(fast ? { ...v, x: v.x + project(vx), y: v.y + project(vy) } : v);
    if (Math.abs(goal.x - v.x) < 0.5 && Math.abs(goal.y - v.y) < 0.5) return;
    if (reducedMotion()) return this.setView(goal);
    let left = 2;
    const end = () => { if (--left === 0) { this.flingStop = null; this.queueBase(); } };
    const cx = spring(v.x, goal.x, fast ? vx : 0, { response: 0.55, damping: 1 }, (x) => this.setView({ ...this.doc.view, x }, false), end);
    const cy = spring(v.y, goal.y, fast ? vy : 0, { response: 0.55, damping: 1 }, (y) => this.setView({ ...this.doc.view, y }, false), end);
    this.flingStop = () => { cx(); cy(); };
  }
  private startPan(id: number, x: number, y: number) {
    this.stopFling();
    const tx = new Tracker(), ty = new Tracker();
    tx.add(x); ty.add(y);
    this.action = { kind: "pan", id, x0: x, y0: y, v0: { ...this.doc.view }, axis: hasSheets(this.doc) ? "" : "free", tx, ty };
  }
  private zoomAt(sx: number, sy: number, f: number) {
    const v = this.doc.view;
    const s = clamp(v.s * f, 0.08, 8);
    const k = s / v.s;
    this.setView({ s, x: sx - (sx - v.x) * k, y: sy - (sy - v.y) * k });
  }
  /** Cheap during gestures: move the cached bitmap with CSS, repaint when settled. */
  private deferRender() {
    const v = this.doc.view, R = this.R, M = this.M;
    const k = v.s / R.s;
    const tx = v.x + M - k * (M + R.x), ty = v.y + M - k * (M + R.y);
    this.base.style.transformOrigin = "0 0";
    this.base.style.transform = `translate(${tx}px, ${ty}px) scale(${k})`;
    this.applyBackground();
    this.queueOver();
    this.placeTextEditor();
    clearTimeout(this.settle);
    // Repaint right away when the view nears the edge of what is drawn or the zoom drifts,
    // so content never pops in; otherwise wait for the gesture to rest.
    const W = this.stage.clientWidth, H = this.stage.clientHeight, slack = M * 0.3;
    const covered = tx - M <= -slack && ty - M <= -slack && tx - M + k * (W + 2 * M) >= W + slack && ty - M + k * (H + 2 * M) >= H + slack;
    if (!covered || k < 0.75 || k > 1.35) this.queueBase();
    else this.settle = window.setTimeout(() => this.queueBase(), 140);
  }
  private applyBackground() {
    const { view: v, bg, paper } = this.doc;
    const p = PAPERS[paper];
    const g = GRID * v.s;
    const st = this.stage.style;
    this.el.classList.toggle("dark", p.dark);
    this.el.classList.toggle("paged", hasSheets(this.doc));
    if (hasSheets(this.doc)) {
      st.backgroundColor = p.dark ? "var(--desk-dark, #101216)" : "var(--desk, #e7e9ee)";
      st.backgroundImage = "none";
      return;
    }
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
  }
  private resize() {
    const dpr = devicePixelRatio || 1;
    const w = this.stage.clientWidth, h = this.stage.clientHeight;
    // Overscan: as much margin as fits a ~12 megapixel budget, at most 420px a side.
    const B = 12e6 / (dpr * dpr);
    const m = (-(2 * (w + h)) + Math.sqrt(4 * (w + h) ** 2 - 16 * (w * h - B))) / 8;
    this.M = Math.round(clamp(isFinite(m) ? m : 0, 0, 420));
    const M = this.M;
    for (const c of [this.base, this.over]) {
      const o = c === this.base ? M : 0;
      c.width = Math.max(1, Math.round((w + 2 * o) * dpr));
      c.height = Math.max(1, Math.round((h + 2 * o) * dpr));
      c.style.width = w + 2 * o + "px";
      c.style.height = h + 2 * o + "px";
      c.style.left = c.style.top = -o + "px";
    }
    if (hasSheets(this.doc) && this.doc.view.x === 40 && this.doc.view.y === 40 && this.doc.view.s === 1) this.resetView();
    this.sizeStrip();
    this.renderBase();
    this.renderOver();
  }

  /* ================= rendering ================= */
  private queueBase() {
    if (this.baseQueued) return;
    this.baseQueued = true;
    requestAnimationFrame(() => { this.baseQueued = false; this.renderBase(); this.renderStrip(); });
  }
  private queueOver() {
    if (this.overQueued) return;
    this.overQueued = true;
    requestAnimationFrame(() => { this.overQueued = false; this.renderOver(); });
  }
  private hideSet(): Set<string> {
    const h = new Set(this.hidden);
    this.sel?.ids.forEach((id) => h.add(id));
    if (this.editing) h.add(this.editing.obj.id);
    return h;
  }
  private renderBase() {
    const dpr = devicePixelRatio || 1;
    const v = this.doc.view;
    const ctx = this.bctx;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, this.base.width, this.base.height);
    const M = this.M;
    ctx.setTransform(dpr * v.s, 0, 0, dpr * v.s, dpr * (v.x + M), dpr * (v.y + M));
    const vp: Box = { x0: (-M - v.x) / v.s, y0: (-M - v.y) / v.s, x1: (this.stage.clientWidth + M - v.x) / v.s, y1: (this.stage.clientHeight + M - v.y) / v.s };
    renderScene(ctx, this.doc, { scale: v.s, vp, hide: this.hideSet(), replayFrom: this.replay?.from, replayT: this.replay ? this.replay.t : null });
    this.R = { ...v };
    this.base.style.transform = "";
  }
  private liveStroke(): Stroke | null {
    const a = this.action;
    if (a?.kind === "draw") return a.tip.length && !a.snap && a.ruler == null && !a.held ? { ...a.stroke, pts: a.stroke.pts.concat(a.tip) } : a.stroke;
    if (a?.kind === "shape") return shapeStroke(this.prefs.shape === "auto" ? "line" : this.prefs.shape, a.a, a.b, this.template());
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
      for (const o of this.doc.objects) if (sel.ids.has(o.id)) drawObject(ctx, o, dark);
      for (const s of this.doc.strokes) if (sel.ids.has(s.id)) drawStroke(ctx, s, { scale: v.s * sel.sc, dark });
      ctx.restore();
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const accent = dark ? "#8fb6ff" : "#3a70b8";
    const a = this.action;
    if (this.zb) {
      const z = this.zb;
      ctx.strokeStyle = accent; ctx.lineWidth = 2.5;
      ctx.strokeRect(z.x * v.s + v.x, z.y * v.s + v.y, z.w * v.s, z.h * v.s);
      ctx.fillStyle = withAlpha("#3a70b8", 0.08);
      ctx.fillRect(z.x * v.s + v.x, z.y * v.s + v.y, z.w * v.s, z.h * v.s);
    }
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
    if (this.ruler) this.drawRuler(ctx, dark);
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
    } else if (t === "text") {
      ctx.beginPath(); ctx.moveTo(h.x, h.y - 11); ctx.lineTo(h.x, h.y + 11); ctx.moveTo(h.x - 5, h.y - 11); ctx.lineTo(h.x + 5, h.y - 11); ctx.moveTo(h.x - 5, h.y + 11); ctx.lineTo(h.x + 5, h.y + 11); ctx.stroke();
    } else if (t === "sticker") {
      ctx.save(); ctx.globalAlpha = 0.6; ctx.font = textFont(34 * this.doc.view.s); ctx.textAlign = "center"; ctx.textBaseline = "middle";
      ctx.fillText(this.prefs.sticker, h.x, h.y); ctx.restore();
    } else if (t !== "hand") {
      ctx.beginPath(); ctx.moveTo(h.x - 8, h.y); ctx.lineTo(h.x + 8, h.y); ctx.moveTo(h.x, h.y - 8); ctx.lineTo(h.x, h.y + 8); ctx.stroke();
    }
  }

  /* ----- ruler ----- */
  private rulerLen() { return Math.min(640, this.stage.clientWidth * 0.8); }
  /** Point in ruler-local coordinates (u along, v across). */
  private rulerLocal(x: number, y: number) {
    const r = this.ruler!;
    const dx = x - r.cx, dy = y - r.cy, c = Math.cos(r.a), s = Math.sin(r.a);
    return { u: dx * c + dy * s, v: -dx * s + dy * c };
  }
  private rulerScreen(u: number, v: number) {
    const r = this.ruler!, c = Math.cos(r.a), s = Math.sin(r.a);
    return { x: r.cx + u * c - v * s, y: r.cy + u * s + v * c };
  }
  private onRuler(x: number, y: number) {
    if (!this.ruler) return false;
    const { u, v } = this.rulerLocal(x, y);
    return Math.abs(u) <= this.rulerLen() / 2 && Math.abs(v) <= RULER_W / 2;
  }
  private drawRuler(ctx: CanvasRenderingContext2D, dark: boolean) {
    const r = this.ruler!, L = this.rulerLen();
    ctx.save();
    ctx.translate(r.cx, r.cy);
    ctx.rotate(r.a);
    ctx.fillStyle = dark ? "rgba(40,50,70,0.82)" : "rgba(255,255,255,0.78)";
    ctx.strokeStyle = "#1e3a66";
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.roundRect(-L / 2, -RULER_W / 2, L, RULER_W, 8);
    ctx.fill(); ctx.stroke();
    ctx.lineWidth = 1;
    ctx.strokeStyle = dark ? "#cfd8ea" : "#1e3a66";
    for (let u = -L / 2 + 10, i = 0; u < L / 2 - 4; u += 10, i++) {
      const len = i % 5 === 0 ? 14 : 7;
      ctx.beginPath(); ctx.moveTo(u, -RULER_W / 2); ctx.lineTo(u, -RULER_W / 2 + len); ctx.moveTo(u, RULER_W / 2); ctx.lineTo(u, RULER_W / 2 - len); ctx.stroke();
    }
    let deg = Math.round(((r.a * 180) / Math.PI) % 360);
    if (deg < 0) deg += 360;
    ctx.fillStyle = dark ? "#fff" : "#1e3a66";
    ctx.font = "700 14px system-ui, sans-serif";
    ctx.textAlign = "center"; ctx.textBaseline = "middle";
    ctx.fillText(`${deg}°`, 0, 0);
    ctx.beginPath(); ctx.arc(L / 2 - 22, 0, 11, 0, 7); ctx.fillStyle = "#3a70b8"; ctx.fill();
    ctx.fillStyle = "#fff"; ctx.font = "700 13px system-ui"; ctx.fillText("⟳", L / 2 - 22, 1);
    ctx.restore();
  }

  /* ----- zoom box strip ----- */
  private sizeStrip() {
    if (!this.zb) return;
    const dpr = devicePixelRatio || 1;
    const w = Math.max(this.stage.clientWidth - 20, 100);
    this.stripCanvas.width = Math.round(w * dpr);
    this.stripCanvas.height = Math.round(STRIP_H * dpr);
    this.stripCanvas.style.width = w + "px";
    this.stripCanvas.style.height = STRIP_H + "px";
    this.zb.h = (STRIP_H * this.zb.w) / w;
    this.renderStrip();
  }
  private stripScale() { return (this.stripCanvas.clientWidth || 1) / (this.zb?.w || 1); }
  private renderStrip(live?: Stroke) {
    const z = this.zb;
    if (!z) return;
    const dpr = devicePixelRatio || 1;
    const sc = this.stripScale();
    const ctx = this.stripCanvas.getContext("2d")!;
    const p = PAPERS[this.doc.paper];
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.fillStyle = hasSheets(this.doc) ? "#e7e9ee" : p.bg;
    ctx.fillRect(0, 0, this.stripCanvas.width, this.stripCanvas.height);
    ctx.setTransform(dpr * sc, 0, 0, dpr * sc, -z.x * sc * dpr, -z.y * sc * dpr);
    if (!hasSheets(this.doc) && this.doc.bg !== "blank") {
      ctx.strokeStyle = p.line; ctx.lineWidth = 1 / sc;
      for (let y = Math.ceil(z.y / GRID) * GRID; y < z.y + z.h; y += GRID) { ctx.beginPath(); ctx.moveTo(z.x, y); ctx.lineTo(z.x + z.w, y); ctx.stroke(); }
    }
    renderScene(ctx, this.doc, { scale: sc, vp: { x0: z.x, y0: z.y, x1: z.x + z.w, y1: z.y + z.h }, hide: this.hideSet() });
    if (live) drawStroke(ctx, live, { scale: sc, dark: p.dark });
  }
  private bindStrip() {
    const c = this.stripCanvas;
    const pos = (e: PointerEvent) => {
      const r = c.getBoundingClientRect(), z = this.zb!, sc = this.stripScale();
      return { x: z.x + (e.clientX - r.left) / sc, y: z.y + (e.clientY - r.top) / sc, sx: e.clientX - r.left };
    };
    c.addEventListener("pointerdown", (e) => {
      if (!this.zb || (e.pointerType === "touch" && !this.prefs.fingerDraws)) return;
      if (this.doc.locked) return this.toast("Page is locked");
      try { c.setPointerCapture(e.pointerId); } catch { /* synthetic */ }
      const p = pos(e);
      this.zAction = { id: e.pointerId, stroke: this.newStroke(p, this.press(e)) };
      this.renderStrip(this.zAction.stroke);
    });
    c.addEventListener("pointermove", (e) => {
      const za = this.zAction;
      if (!za || za.id !== e.pointerId) return;
      const evs = e.getCoalescedEvents?.().length ? e.getCoalescedEvents() : [e];
      for (const ce of evs) this.addPoint(za.stroke, pos(ce), this.press(ce), this.stripScale());
      this.renderStrip(za.stroke);
    });
    const end = (e: PointerEvent) => {
      const za = this.zAction;
      if (!za || za.id !== e.pointerId) return;
      this.zAction = null;
      this.commit({ strokes: [...this.doc.strokes, za.stroke] });
      if (pos(e).sx > c.clientWidth * 0.82) this.zbStep("right");
    };
    c.addEventListener("pointerup", end);
    c.addEventListener("pointercancel", end);
    this.strip.querySelector(".zb-btns")!.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest<HTMLElement>("[data-zb]");
      if (b) this.zbStep(b.dataset.zb as "left" | "right" | "newline" | "close");
    });
  }
  private zbStep(dir: "left" | "right" | "newline" | "close") {
    const z = this.zb;
    if (!z) return;
    if (dir === "close") return this.toggleZoom();
    let right = Infinity;
    if (hasSheets(this.doc)) {
      const r = sheetRects(this.doc)[this.currentSheet()];
      right = r.x + r.w;
    }
    if (dir === "left") z.x -= z.w * 0.5;
    else if (dir === "right") {
      z.x += z.w * 0.55;
      if (z.x + z.w * 0.4 > right) dir = "newline";
    }
    if (dir === "newline") { z.x = z.lineX; z.y += z.h; }
    // Keep the box on screen.
    const v = this.doc.view;
    const sy = z.y * v.s + v.y;
    if (sy + z.h * v.s > this.stage.clientHeight - 260) this.setView({ ...v, y: v.y - z.h * v.s });
    this.renderStrip();
    this.queueOver();
  }

  /* ----- text editing ----- */
  private measureText(o: PageObject): number {
    const c = document.createElement("canvas").getContext("2d")!;
    const f = o.font ?? 20;
    c.font = textFont(f);
    return Math.max(1, wrapText(c, o.text ?? "", o.w).length) * f * 1.35;
  }
  private editText(o: PageObject, isNew: boolean) {
    this.finishText();
    const ta = document.createElement("textarea");
    ta.className = "ink-text";
    ta.dir = "auto";
    ta.value = o.text ?? "";
    ta.spellcheck = true;
    this.stage.appendChild(ta);
    this.editing = { obj: { ...o }, isNew, ta };
    ta.addEventListener("input", () => {
      if (!this.editing) return;
      this.editing.obj.text = ta.value;
      this.placeTextEditor();
    });
    ta.addEventListener("keydown", (e) => { if (e.key === "Escape") { e.stopPropagation(); ta.blur(); } });
    ta.addEventListener("blur", () => this.finishText());
    ta.addEventListener("pointerdown", (e) => e.stopPropagation());
    this.placeTextEditor();
    this.queueBase();
    setTimeout(() => ta.focus(), 0);
  }
  private placeTextEditor() {
    const ed = this.editing;
    if (!ed) return;
    const v = this.doc.view, o = ed.obj, ta = ed.ta;
    const f = (o.font ?? 20) * v.s;
    if (o.kind === "sticky") {
      ta.classList.add("sticky");
      Object.assign(ta.style, {
        left: `${(o.x + STICKY_PAD) * v.s + v.x - 4}px`, top: `${(o.y + STICKY_PAD) * v.s + v.y - 4}px`, width: `${(o.w - STICKY_PAD * 2) * v.s + 8}px`,
        height: `${(o.h - STICKY_PAD * 2) * v.s + 8}px`, fontSize: `${f}px`, lineHeight: "1.35", color: STICKY_INK,
      });
      return;
    }
    Object.assign(ta.style, {
      left: `${o.x * v.s + v.x - 4}px`, top: `${o.y * v.s + v.y - 4}px`, width: `${o.w * v.s + 8}px`,
      fontSize: `${f}px`, lineHeight: "1.35", color: o.color ?? "#14213d",
    });
    ta.style.height = "auto";
    ta.style.height = `${Math.max(ta.scrollHeight, f * 1.35 + 8)}px`;
  }
  private finishText() {
    const ed = this.editing;
    if (!ed) return;
    this.editing = null;
    ed.ta.remove();
    const o = ed.obj;
    const exists = this.doc.objects.some((x) => x.id === o.id);
    if (o.kind === "sticky") {
      // A blank sticky stays: it can be written on with the pen.
      const objects = exists ? this.doc.objects.map((x) => (x.id === o.id ? o : x)) : [...this.doc.objects, o];
      this.commit({ objects });
      return;
    }
    if (!(o.text ?? "").trim()) {
      if (exists) this.commit({ objects: this.doc.objects.filter((x) => x.id !== o.id) });
      else this.queueBase();
      return;
    }
    o.h = this.measureText(o);
    const objects = exists ? this.doc.objects.map((x) => (x.id === o.id ? o : x)) : [...this.doc.objects, o];
    this.commit({ objects });
  }

  /* ================= input ================= */
  private effectiveTool(): Tool {
    const h = this.hold;
    return h === "eraser" ? "eraser" : h === "lasso" ? "lasso" : h === "hand" ? "hand" : h === "laser" ? "laser" : h === "highlighter" || h === "line" ? "pen" : this.prefs.tool;
  }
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
    return { brush: p.brush, color: p.color, color2: p.color2, size: this.size, layer: this.doc.activeLayer, fill: p.shapeFill ? withAlpha(p.color.startsWith("#") ? p.color : "#3a70b8", 0.22) : undefined };
  }
  private press(e: PointerEvent) {
    if (e.pointerType !== "pen") return 0.5;
    const p = Math.max(e.pressure || 0, 0.02);
    return this.prefs.curve === "soft" ? Math.pow(p, 0.6) : this.prefs.curve === "firm" ? Math.pow(p, 1.6) : p;
  }
  private newStroke(w: Pt, p: number): Stroke {
    const pr = this.prefs;
    const hl = this.hold === "highlighter";
    const brush: BrushId = hl ? "highlighter" : pr.brush;
    const size = hl ? pr.sizes.highlighter ?? brushDef("highlighter").size : this.size;
    return {
      id: uid(), brush, color: hl ? HIGHLIGHT : pr.color, color2: pr.color2, size, pts: [w.x, w.y, p],
      seed: (Math.random() * 2 ** 31) | 0, layer: this.doc.activeLayer, t: Date.now(),
    };
  }
  /** Append a smoothed point; returns false when it was too close to add. */
  private addPoint(s: Stroke, w: Pt, p: number, scale: number): boolean {
    const pts = s.pts, n = pts.length / 3;
    const k = this.prefs.stabilizer;
    const lx = pts[(n - 1) * 3], ly = pts[(n - 1) * 3 + 1], lp = pts[(n - 1) * 3 + 2];
    const nx = lx + (w.x - lx) * (1 - k), ny = ly + (w.y - ly) * (1 - k);
    if (Math.hypot(nx - lx, ny - ly) * scale < 0.7) return false;
    pts.push(nx, ny, lp * 0.55 + p * 0.45);
    return true;
  }
  private editable(item: { layer?: string }) {
    const l = this.doc.layers.find((x) => x.id === layerOf(this.doc, item));
    return !!l && l.visible && !l.locked;
  }
  /** A small, roughly square closed stroke becomes a checkbox. */
  private checkFrom(s: Stroke): PageObject | null {
    if (brushDef(s.brush).fixedColor || s.brush === "highlighter") return null;
    const r = recognizeShape(this.strokePoly(s));
    if (!r || r.kind !== "rect") return null;
    const w = r.box.x1 - r.box.x0, h = r.box.y1 - r.box.y0;
    if (w < 12 || h < 12 || w > 64 || h > 64 || w / h > 1.4 || h / w > 1.4) return null;
    const size = Math.max(18, Math.round((w + h) / 2));
    const cx = (r.box.x0 + r.box.x1) / 2, cy = (r.box.y0 + r.box.y1) / 2;
    return { id: uid(), kind: "check", x: cx - size / 2, y: cy - size / 2, w: size, h: size, color: s.color, checked: false, layer: s.layer ?? this.doc.activeLayer, t: Date.now() };
  }
  toggleCheck(id: string) {
    this.commit({ objects: this.doc.objects.map((o) => (o.id === id ? { ...o, checked: !o.checked } : o)) });
    navigator.vibrate?.(8);
  }

  private objectAt(w: Pt, kind?: PageObject["kind"]): PageObject | null {
    for (let i = this.doc.objects.length - 1; i >= 0; i--) {
      const o = this.doc.objects[i];
      if (kind && o.kind !== kind) continue;
      if (this.editable(o) && w.x >= o.x && w.x <= o.x + o.w && w.y >= o.y && w.y <= o.y + o.h) return o;
    }
    return null;
  }

  private down(e: PointerEvent) {
    this.bar.closePop();
    this.stopFling();
    this.hideChip();
    if (e.pointerType === "pen" && this.hoverBtn) this.hoverBtn.touched = true;
    const { x, y } = this.pos(e);
    const now = performance.now();
    try { this.over.setPointerCapture(e.pointerId); } catch { /* synthetic pointers */ }
    if (this.ringOpen) { this.closeRing(); return; }
    const size = Math.max(e.width || 0, e.height || 0);
    if (e.pointerType === "touch") {
      // Palm rejection: ignore touches while the pen is down, hovering or just lifted, and big contact patches.
      if (this.penDown || now - this.lastPen < 350 || size > 40) { this.rejected.add(e.pointerId); return; }
      this.ptrs.set(e.pointerId, { type: "touch", x, y, sx: x, sy: y, t0: now, size });
      const n = this.touchCount();
      if (n === 1) this.tap = { t: now, maxN: 1, moved: 0, s0: this.doc.view.s };
      else if (this.tap && now - this.tap.t < 250) this.tap.maxN = Math.max(this.tap.maxN, n);
      else this.tap = null;
      if (n >= 2) {
        this.cancelAction();
        const [a, b] = this.touches();
        if (this.ruler && this.onRuler(a.x, a.y) && this.onRuler(b.x, b.y)) {
          this.action = { kind: "rulerrot", a0: this.ruler.a, ang0: Math.atan2(b.y - a.y, b.x - a.x), c0: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }, r0: { x: this.ruler.cx, y: this.ruler.cy } };
          return;
        }
        this.action = { kind: "pinch", cx: (a.x + b.x) / 2, cy: (a.y + b.y) / 2, d: Math.hypot(a.x - b.x, a.y - b.y) || 1, view: { ...this.doc.view } };
        return;
      }
      if (this.ruler && this.onRuler(x, y)) { this.action = { kind: "rulermove", id: e.pointerId, lx: x, ly: y }; return; }
      if (this.zb && this.inZoomBox(x, y)) { this.action = { kind: "zbmove", id: e.pointerId, lx: x, ly: y }; return; }
      const fingersDraw = this.prefs.fingerDraws && !(this.prefs.stylus.penOnly && penSeen);
      const cb = this.doc.locked ? null : this.objectAt(this.world(x, y), "check");
      if (cb) this.action = { kind: "check", id: e.pointerId, obj: cb.id, sx: x, sy: y, moved: 0 };
      else if (fingersDraw && this.prefs.tool !== "hand") this.begin(e, x, y, false);
      else {
        this.startPan(e.pointerId, x, y);
        this.panStart = { id: e.pointerId, t: now, view: { ...this.doc.view } };
      }
      return;
    }
    let fingerTool: HoldTool | null = null;
    if (e.pointerType === "pen") {
      this.penDown = true; this.lastPen = now;
      markPenSeen();
      fingerTool = this.rejectTouches(x, y, now);
    }
    this.ptrs.set(e.pointerId, { type: e.pointerType, x, y, sx: x, sy: y, t0: now, size });
    if (e.pointerType === "mouse" && (e.button === 1 || this.space)) {
      this.startPan(e.pointerId, x, y);
      return;
    }
    if (e.pointerType === "mouse" && e.button !== 0) return;
    if (e.pointerType === "mouse" && this.ruler) {
      const { u, v } = this.rulerLocal(x, y);
      if (Math.hypot(u - (this.rulerLen() / 2 - 22), v) < 14) { this.action = { kind: "rulerspin", id: e.pointerId }; return; }
      if (this.onRuler(x, y) && Math.abs(Math.abs(v) - RULER_W / 2) > 14) { this.action = { kind: "rulermove", id: e.pointerId, lx: x, ly: y }; return; }
    }
    if (e.pointerType === "mouse" && this.zb && this.inZoomBox(x, y) && this.prefs.tool === "hand") {
      this.action = { kind: "zbmove", id: e.pointerId, lx: x, ly: y };
      return;
    }
    this.hold = null;
    if (e.pointerType === "pen") {
      const btn = this.prefs.stylus.penButton;
      if (e.buttons & 32) this.hold = "eraser";
      else if (e.buttons & 2 && btn !== "none") this.hold = btn;
      else if (fingerTool) this.hold = fingerTool;
    }
    this.begin(e, x, y, true);
  }

  /**
   * The pen just touched down. Every finger already on the glass is either a
   * deliberate "hold a finger" modifier (small, still, far from the pen) or a
   * palm: palms are dropped, and a pan they started moments ago is undone.
   */
  private rejectTouches(px: number, py: number, now: number): HoldTool | null {
    const st = this.prefs.stylus;
    let modifier: HoldTool | null = null;
    for (const [id, t] of this.ptrs) {
      if (t.type !== "touch") continue;
      const still = Math.hypot(t.x - t.sx, t.y - t.sy) < 12;
      const far = Math.hypot(t.x - px, t.y - py) > 200;
      if (st.fingerHold !== "none" && still && far && t.size <= 30 && now - t.t0 > 150) { modifier = st.fingerHold; continue; }
      this.ptrs.delete(id);
      this.rejected.add(id);
      const ps = this.panStart;
      if (ps && ps.id === id && now - ps.t < 500) this.setView(ps.view);
    }
    const a = this.action;
    if (a && (a.kind === "pan" || a.kind === "pinch" || a.kind === "rulerrot" || ("id" in a && this.rejected.has(a.id)))) this.cancelAction();
    this.tap = null;
    this.panStart = null;
    return modifier;
  }
  private inZoomBox(x: number, y: number) {
    const z = this.zb!, v = this.doc.view;
    return x >= z.x * v.s + v.x && x <= (z.x + z.w) * v.s + v.x && y >= z.y * v.s + v.y && y <= (z.y + z.h) * v.s + v.y;
  }

  private begin(e: PointerEvent, sx: number, sy: number, allowSel: boolean) {
    const tool = this.effectiveTool();
    const w = this.world(sx, sy);
    this.finishText();
    if (this.doc.locked && tool !== "hand" && tool !== "laser") {
      if (performance.now() - this.lockToastAt > 2500) { this.toast("Page is locked. Unlock it from the ⋯ menu."); this.lockToastAt = performance.now(); }
      this.startPan(e.pointerId, sx, sy);
      return;
    }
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
    if (tool !== "eraser" && tool !== "lasso" && tool !== "laser") {
      const cb = this.objectAt(w, "check");
      if (cb) { this.action = { kind: "check", id: e.pointerId, obj: cb.id, sx, sy, moved: 0 }; return; }
    }
    if (tool === "pen" || (tool === "shape" && this.prefs.shape === "auto")) {
      let ruler: number | null = null;
      let start = w;
      if (this.ruler) {
        const { u, v } = this.rulerLocal(sx, sy);
        if (Math.abs(u) <= this.rulerLen() / 2 + 30 && Math.abs(Math.abs(v) - RULER_W / 2) < 28) {
          ruler = Math.sign(v || 1) * (RULER_W / 2);
          const p = this.rulerScreen(u, ruler);
          start = this.world(p.x, p.y);
        }
      }
      const stroke = this.newStroke(start, this.press(e));
      const line = this.hold === "line" && ruler == null;
      this.action = { kind: "draw", id: e.pointerId, stroke, screen: [{ x: sx, y: sy }], anchor: { x: sx, y: sy }, timer: 0, held: line, snap: line, sx, sy, ruler, auto: tool === "shape", tip: [] };
      if (ruler == null && tool === "pen" && !line) this.armHold();
    } else if (tool === "eraser") {
      this.action = { kind: "erase", id: e.pointerId, removed: new Set(), work: this.prefs.eraserMode === "pixel" ? this.doc.strokes.slice() : null };
      this.eraseAt(w);
    } else if (tool === "lasso") {
      const hit = this.objectAt(w);
      if (hit) {
        const ids = new Set([hit.id]);
        // A sticky note carries the ink written on it.
        if (hit.kind === "sticky") for (const st of this.doc.strokes) {
          const b = strokeBox(st);
          if (this.editable(st) && b.x0 >= hit.x - 2 && b.y0 >= hit.y - 2 && b.x1 <= hit.x + hit.w + 2 && b.y1 <= hit.y + hit.h + 2) ids.add(st.id);
        }
        this.selectIds(ids); this.action = { kind: "selmove", id: e.pointerId, lx: sx, ly: sy }; return;
      }
      this.action = { kind: "lasso", id: e.pointerId, poly: [w] };
    } else if (tool === "shape") {
      const p = this.snapPt(w);
      this.action = { kind: "shape", id: e.pointerId, a: p, b: p };
    } else if (tool === "sticky") {
      const hit = this.objectAt(w, "sticky");
      if (hit) this.editText(hit, false);
      else {
        const size = 200;
        this.editText({ id: uid(), kind: "sticky", x: w.x - size / 2, y: w.y - 24, w: size, h: size, font: 18, color: this.prefs.sticky, text: "", layer: this.doc.activeLayer, t: Date.now() }, true);
      }
    } else if (tool === "text") {
      const hit = this.objectAt(w, "text") ?? this.objectAt(w, "sticky");
      if (hit) this.editText(hit, false);
      else {
        const f = this.prefs.textSize;
        this.editText({ id: uid(), kind: "text", x: w.x, y: w.y - f * 0.6, w: Math.max(260, Math.min(520, (this.stage.clientWidth - sx - 30) / this.doc.view.s)), h: f * 1.35, font: f, color: this.prefs.color, text: "", layer: this.doc.activeLayer, t: Date.now() }, true);
      }
    } else if (tool === "sticker") {
      const size = 64;
      const o: PageObject = { id: uid(), kind: "sticker", x: w.x - size / 2, y: w.y - size / 2, w: size, h: size, text: this.prefs.sticker, layer: this.doc.activeLayer, t: Date.now() };
      this.commit({ objects: [...this.doc.objects, o] });
    } else if (tool === "check") {
      const size = 28;
      const p = this.snapPt(w);
      const o: PageObject = { id: uid(), kind: "check", x: p.x - size / 2, y: p.y - size / 2, w: size, h: size, color: this.prefs.color, checked: false, layer: this.doc.activeLayer, t: Date.now() };
      this.commit({ objects: [...this.doc.objects, o] });
      navigator.vibrate?.(8);
    } else if (tool === "laser") {
      this.action = { kind: "laser", id: e.pointerId };
      this.trail.push({ x: sx, y: sy, t: performance.now() });
    } else {
      this.startPan(e.pointerId, sx, sy);
    }
    this.queueOver();
  }
  private snapPt(p: Pt): Pt {
    if (!this.prefs.snap) return p;
    const g = GRID / 2;
    return { x: Math.round(p.x / g) * g, y: Math.round(p.y / g) * g };
  }

  private touches() { return [...this.ptrs.values()].filter((p) => p.type === "touch"); }
  private touchCount() { return this.touches().length; }

  private move(e: PointerEvent) {
    if (this.rejected.has(e.pointerId)) return;
    const known = this.ptrs.get(e.pointerId);
    const { x, y } = this.pos(e);
    if (e.pointerType === "pen") this.lastPen = performance.now();
    if (!known) {
      if (e.pointerType === "pen") {
        const btn = (e.buttons & 2) !== 0;
        if (btn && !this.hoverBtn) this.hoverBtn = { touched: false };
        else if (!btn && this.hoverBtn) {
          const hb = this.hoverBtn;
          this.hoverBtn = null;
          const cmd = this.prefs.stylus.buttonTap;
          if (!hb.touched && cmd && cmd !== "none") this.runCommand(cmd);
        }
      }
      if (e.pointerType !== "touch") {
        this.hover = { x, y };
        this.hold = e.pointerType === "pen" && (e.buttons & 32) !== 0 ? "eraser" : null;
        this.queueOver();
      }
      return;
    }
    if (known.type === "touch" && this.tap) this.tap.moved = Math.max(this.tap.moved, Math.hypot(x - known.sx, y - known.sy));
    known.x = x; known.y = y;
    const a = this.action;
    if (!a) return;
    if (a.kind === "check") { a.moved = Math.max(a.moved, Math.hypot(x - a.sx, y - a.sy)); return; }
    if (a.kind === "pinch" || a.kind === "rulerrot") {
      const [p, q] = this.touches();
      if (!p || !q) return;
      const cx = (p.x + q.x) / 2, cy = (p.y + q.y) / 2;
      if (a.kind === "rulerrot") {
        this.ruler = { cx: a.r0.x + cx - a.c0.x, cy: a.r0.y + cy - a.c0.y, a: a.a0 + Math.atan2(q.y - p.y, q.x - p.x) - a.ang0 };
        const deg = (this.ruler.a * 180) / Math.PI;
        const snapTo = Math.round(deg / 45) * 45;
        if (Math.abs(deg - snapTo) < 2.5) this.ruler.a = (snapTo * Math.PI) / 180;
        this.queueOver();
        return;
      }
      const d = Math.hypot(p.x - q.x, p.y - q.y) || 1;
      const s = clamp(a.view.s * (d / a.d), 0.08, 8), k = s / a.view.s;
      this.setView({ s, x: cx - (a.cx - a.view.x) * k, y: cy - (a.cy - a.view.y) * k });
      return;
    }
    if (a.kind !== "pan" && "id" in a && a.id !== e.pointerId) return;
    const evs = e.getCoalescedEvents?.().length ? e.getCoalescedEvents() : [e];
    switch (a.kind) {
      case "pan": {
        a.tx.add(x); a.ty.add(y);
        let dx = x - a.x0, dy = y - a.y0;
        // Pages lock to the direction the scroll started in, like a scroll view.
        if (!a.axis) {
          if (Math.hypot(dx, dy) < 8) break;
          a.axis = Math.abs(dy) > Math.abs(dx) * 1.15 ? "y" : Math.abs(dx) > Math.abs(dy) * 1.15 ? "x" : "free";
          a.x0 = x - (a.axis === "y" ? 0 : dx); a.y0 = y - (a.axis === "x" ? 0 : dy);
          dx = x - a.x0; dy = y - a.y0;
        }
        if (a.axis === "y") dx = 0; else if (a.axis === "x") dy = 0;
        this.setView(this.softView({ ...a.v0, x: a.v0.x + dx, y: a.v0.y + dy }), false);
        break;
      }
      case "draw": {
        this.hover = { x, y };
        for (const ce of evs) this.extend(a, ce);
        const w = this.world(x, y), pr = this.press(e);
        a.tip = [w.x, w.y, pr];
        // Predicted points carry the line a little ahead of the tip (capped, so it never overshoots far).
        const pe = e.getPredictedEvents?.();
        const last = pe?.length ? pe[pe.length - 1] : null;
        if (last) {
          const q = this.pos(last);
          const d = Math.hypot(q.x - x, q.y - y);
          if (d > 0.5 && d < 40) {
            const k = Math.min(1, 14 / d);
            const qw = this.world(x + (q.x - x) * k, y + (q.y - y) * k);
            a.tip.push(qw.x, qw.y, pr);
          }
        }
        this.queueOver();
        break;
      }
      case "erase":
        for (const ce of evs) { const p = this.pos(ce); this.eraseAt(this.world(p.x, p.y)); }
        this.hover = { x, y };
        this.queueOver();
        break;
      case "lasso":
        for (const ce of evs) { const p = this.pos(ce); a.poly.push(this.world(p.x, p.y)); }
        this.queueOver();
        break;
      case "shape":
        a.b = this.snapPt(this.world(x, y));
        this.queueOver();
        break;
      case "laser":
        for (const ce of evs) { const p = this.pos(ce); this.trail.push({ x: p.x, y: p.y, t: performance.now() }); }
        this.queueOver();
        break;
      case "selmove":
        if (this.sel) {
          this.sel.dx += (x - a.lx) / this.doc.view.s; this.sel.dy += (y - a.ly) / this.doc.view.s;
          a.lx = x; a.ly = y;
          this.queueOver();
        }
        break;
      case "selscale":
        if (this.sel) { this.sel.sc = clamp(a.sc0 * (Math.hypot(x - a.ox, y - a.oy) / a.d0), 0.1, 10); this.queueOver(); }
        break;
      case "rulermove":
        if (this.ruler) { this.ruler.cx += x - a.lx; this.ruler.cy += y - a.ly; a.lx = x; a.ly = y; this.queueOver(); }
        break;
      case "rulerspin":
        if (this.ruler) { this.ruler.a = Math.atan2(y - this.ruler.cy, x - this.ruler.cx); this.queueOver(); }
        break;
      case "ring":
        this.ringPick(x, y);
        break;
      case "zbmove":
        if (this.zb) {
          this.zb.x += (x - a.lx) / this.doc.view.s; this.zb.y += (y - a.ly) / this.doc.view.s;
          this.zb.lineX = this.zb.x;
          a.lx = x; a.ly = y;
          this.queueOver(); this.renderStrip();
        }
        break;
    }
  }

  private extend(a: DrawAction, e: PointerEvent) {
    const p = this.pos(e);
    a.sx = p.x; a.sy = p.y;
    if (a.ruler != null) {
      const { u } = this.rulerLocal(p.x, p.y);
      const q = this.rulerScreen(u, a.ruler);
      const w = this.world(q.x, q.y);
      const pts = a.stroke.pts;
      a.stroke.pts = [pts[0], pts[1], pts[2], w.x, w.y, this.press(e)];
      return;
    }
    const w = this.world(p.x, p.y);
    if (a.snap) {
      a.stroke.pts = lineAt(a.stroke.pts[0], a.stroke.pts[1], w.x, w.y, 4 / this.doc.view.s);
      return;
    }
    if (a.held) return; // already cleaned into a shape: keep it as it is
    if (!this.addPoint(a.stroke, w, this.press(e), this.doc.view.s)) return;
    a.screen.push({ x: p.x, y: p.y });
    if (!a.auto && Math.hypot(p.x - a.anchor.x, p.y - a.anchor.y) > 7) {
      a.anchor = { x: p.x, y: p.y };
      this.armHold();
    }
  }
  private armHold() {
    const a = this.action;
    if (a?.kind !== "draw") return;
    clearTimeout(a.timer);
    a.timer = window.setTimeout(() => this.onHold(), 480);
  }
  private strokePoly(s: Stroke): Pt[] {
    const poly: Pt[] = [];
    for (let i = 0; i < s.pts.length; i += 3) poly.push({ x: s.pts[i], y: s.pts[i + 1] });
    return poly;
  }
  /** Pen stopped moving: a circle selects, a straight stroke snaps to a line, other closed shapes clean up. */
  private onHold() {
    const a = this.action;
    if (a?.kind !== "draw" || a.held) return;
    const pts = a.stroke.pts;
    const s0 = a.screen[0];
    const still = a.screen.every((p) => Math.hypot(p.x - s0.x, p.y - s0.y) < 7);
    if (still && this.prefs.stylus.holdRing && this.prefs.tool === "pen" && !this.hold) {
      this.action = { kind: "ring", id: a.id };
      this.openRing(s0.x, s0.y);
      this.queueOver();
      return;
    }
    const closed = isClosedLoop(a.screen);
    if (this.prefs.loopHold === "select" && closed) {
      const ids = this.idsInside(this.strokePoly(a.stroke));
      a.held = true;
      a.stroke.pts = [];
      navigator.vibrate?.(14);
      if (ids.size) { this.selectIds(ids); this.toast(`${ids.size} selected`); }
      else this.toast("Nothing inside that circle");
      this.queueOver();
      return;
    }
    if (this.prefs.holdLine && a.screen.length > 4 && straightness(a.screen) > 0.86) {
      a.snap = true; a.held = true;
      const n = pts.length / 3;
      a.stroke.pts = lineAt(pts[0], pts[1], pts[(n - 1) * 3], pts[(n - 1) * 3 + 1], 4 / this.doc.view.s);
      navigator.vibrate?.(10);
      this.queueOver();
      return;
    }
    if (!this.prefs.holdLine) return;
    const poly = this.strokePoly(a.stroke);
    const clean = cleanUp(closed ? recognizeShape(poly) : recognizeOpen(poly), this.template());
    if (!clean) return;
    // Keep the pen's own ink, color and size: only the geometry is cleaned.
    a.stroke = { ...clean, id: a.stroke.id, brush: a.stroke.brush, color: a.stroke.color, size: a.stroke.size, t: a.stroke.t };
    a.held = true; a.snap = false;
    if (closed) {
      const ids = this.idsInside(poly);
      if (ids.size) a.inside = ids;
    }
    navigator.vibrate?.(10);
    this.queueOver();
  }
  private showChip(label: string, at: Pt, run: () => void) {
    const c = this.chip;
    c.textContent = label;
    c.hidden = false;
    const w = c.offsetWidth || 120;
    c.style.left = `${clamp(at.x - w / 2, 8, this.stage.clientWidth - w - 8)}px`;
    c.style.top = `${clamp(at.y, 8, this.stage.clientHeight - 48)}px`;
    c.onclick = () => { this.hideChip(); run(); };
    clearTimeout(this.chipTimer);
    this.chipTimer = window.setTimeout(() => this.hideChip(), 4500);
  }
  private hideChip() { if (!this.chip.hidden) { this.chip.hidden = true; this.chip.onclick = null; } }

  private cancelAction() {
    const a = this.action;
    if (a?.kind === "draw") clearTimeout(a.timer);
    if (a?.kind === "erase") { this.hidden.clear(); this.queueBase(); }
    this.action = null;
    this.queueOver();
  }

  private up(e: PointerEvent, cancelled: boolean) {
    if (this.rejected.delete(e.pointerId)) return;
    if (this.panStart?.id === e.pointerId) this.panStart = null;
    const known = this.ptrs.get(e.pointerId);
    if (e.pointerType === "pen") { this.penDown = false; this.lastPen = performance.now(); }
    if (known) this.ptrs.delete(e.pointerId);
    const a = this.action;
    if (a?.kind === "pinch" || a?.kind === "rulerrot") {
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
    if (e.pointerType !== "touch" && ![...this.ptrs.values()].some((p) => p.type !== "touch")) this.hold = null;
  }

  private finish(a: Action) {
    this.action = null;
    if (a.kind === "ring") {
      if (this.ringHot >= 0) this.runRing(this.ringHot);
      return;
    }
    if (a.kind === "check") {
      if (a.moved < 12) this.toggleCheck(a.obj);
      return;
    }
    if (a.kind === "draw") {
      clearTimeout(a.timer);
      if (!a.auto && !a.held && a.ruler == null && this.prefs.stylus.scratchOut && this.effectiveTool() === "pen" && isScratch(a.screen)) {
        const own = this.strokePoly(a.stroke);
        const ids = new Set(scratchedIds(own, this.doc.strokes.filter((s) => this.editable(s) && !this.hidden.has(s.id))));
        if (ids.size) {
          this.commit({ strokes: this.doc.strokes.filter((s) => !ids.has(s.id)) });
          this.toast("Scratched out. Two-finger tap to undo.");
          this.queueOver();
          return;
        }
      }
      if (a.stroke.pts.length) {
        // End exactly where the pen lifted, not where the smoothing had got to.
        if (!a.snap && !a.held && a.ruler == null && a.tip.length >= 3) a.stroke.pts.push(a.tip[0], a.tip[1], a.tip[2]);
        let s: Stroke = { ...a.stroke, pts: a.stroke.pts.slice() };
        if (a.auto && !a.held) s = cleanUp(recognizeShape(this.strokePoly(s)), this.template()) ?? s;
        const cb = a.ruler == null && (this.prefs.squareCheck || a.auto || a.held) && this.effectiveTool() !== "eraser" ? this.checkFrom(s) : null;
        if (cb) { this.commit({ objects: [...this.doc.objects, cb] }); navigator.vibrate?.(10); }
        else {
          this.commit({ strokes: [...this.doc.strokes, s] });
          const inside = a.inside;
          if (inside?.size) {
            const b = strokeBox(s), v = this.doc.view;
            this.showChip(`Select ${inside.size === 1 ? "1 item" : `${inside.size} items`} instead`, { x: ((b.x0 + b.x1) / 2) * v.s + v.x, y: b.y1 * v.s + v.y + 12 }, () => {
              this.commit({ strokes: this.doc.strokes.filter((x) => x.id !== s.id) });
              this.selectIds(inside);
            });
          }
        }
      }
    } else if (a.kind === "erase") {
      this.hidden.clear();
      if (a.work) {
        if (a.removed.size) this.commit({ strokes: a.work });
        else this.queueBase();
      } else if (a.removed.size) this.commit({ strokes: this.doc.strokes.filter((s) => !a.removed.has(s.id)) });
    } else if (a.kind === "lasso") {
      const ids = this.idsInside(a.poly);
      if (ids.size) this.selectIds(ids);
    } else if (a.kind === "shape") {
      if (Math.hypot(a.b.x - a.a.x, a.b.y - a.a.y) * this.doc.view.s > 6) this.commit({ strokes: [...this.doc.strokes, shapeStroke(this.prefs.shape, a.a, a.b, this.template())] });
    } else if (a.kind === "selmove" || a.kind === "selscale") {
      this.applySel();
    } else if (a.kind === "pan") {
      this.fling(a.tx.velocity(), a.ty.velocity(), a.axis);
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
    const k = e.key.toLowerCase();
    if (e.code === "Space") { this.space = true; e.preventDefault(); }
    else if (mod && k === "z") { e.preventDefault(); e.shiftKey ? this.redo() : this.undo(); }
    else if (mod && k === "y") { e.preventDefault(); this.redo(); }
    else if (mod && k === "c" && this.sel) this.copySel();
    else if (mod && k === "x" && this.sel) { this.copySel(); this.deleteSel(); }
    else if (mod && k === "v") { e.preventDefault(); this.paste(); }
    else if (mod && k === "a") { e.preventDefault(); this.selectIds(new Set([...this.doc.strokes, ...this.doc.objects].filter((i) => this.editable(i)).map((i) => i.id))); }
    else if ((e.key === "Delete" || e.key === "Backspace") && this.sel) this.deleteSel();
    else if (e.key === "Escape") { this.deselect(); this.bar.closePop(); }
    else if (!mod) {
      const m: Record<string, Tool> = { p: "pen", e: "eraser", l: "lasso", s: "shape", h: "hand", t: "text", c: "check" };
      if (m[k]) this.setTool(m[k]);
      else if (k === "r") this.toggleRuler();
      else if (k === "z") this.toggleZoom();
    }
  }

  /* ================= editing ================= */
  private snap(): Snapshot {
    const d = this.doc;
    return { strokes: d.strokes, objects: d.objects, layers: d.layers, sheets: d.sheets, layout: d.layout, flow: d.flow ?? "vertical" };
  }
  private restore(s: Snapshot) {
    const relaid = s.layout !== this.doc.layout || s.flow !== this.doc.flow;
    Object.assign(this.doc, s);
    if (relaid) { this.applyBackground(); this.bar.sync(); }
    if (!this.doc.layers.some((l) => l.id === this.doc.activeLayer)) this.doc.activeLayer = this.doc.layers[0].id;
    this.queueBase(); this.touched(); this.bar.sync();
  }
  private commit(patch: Partial<Snapshot>) {
    Object.assign(this.doc, patch);
    if (this.doc.layout === "endless") this.doc.sheets = fitEndless(this.doc, this.doc.sheets);
    this.hist = this.hist.slice(0, this.hi + 1);
    this.hist.push(this.snap());
    if (this.hist.length > 200) this.hist.shift();
    this.hi = this.hist.length - 1;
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
    if (a.work) {
      let changed = false;
      const next: Stroke[] = [];
      for (const s of a.work) {
        const b = strokeBox(s);
        if (!this.editable(s) || w.x < b.x0 - r || w.x > b.x1 + r || w.y < b.y0 - r || w.y > b.y1 + r) { next.push(s); continue; }
        const runs = eraseSplit(s.pts, w.x, w.y, r + s.size * 0.3);
        if (!runs) { next.push(s); continue; }
        changed = true;
        a.removed.add(s.id);
        for (const run of runs) next.push({ ...s, id: uid(), pts: run, fill: undefined });
      }
      if (changed) { a.work = next; this.doc.strokes = next; this.queueBase(); }
      return;
    }
    let changed = false;
    for (const s of this.doc.strokes) {
      if (a.removed.has(s.id) || !this.editable(s)) continue;
      const b = strokeBox(s);
      if (w.x < b.x0 - r || w.x > b.x1 + r || w.y < b.y0 - r || w.y > b.y1 + r) continue;
      if (circleHitsStroke(s.pts, w.x, w.y, r + s.size / 2)) { a.removed.add(s.id); this.hidden.add(s.id); changed = true; }
    }
    if (changed) this.queueBase();
  }
  private xform(s: Stroke, ox: number, oy: number, dx: number, dy: number, sc: number, fresh = false): Stroke {
    const pts = s.pts.slice();
    for (let i = 0; i < pts.length; i += 3) {
      pts[i] = ox + (pts[i] - ox) * sc + dx;
      pts[i + 1] = oy + (pts[i + 1] - oy) * sc + dy;
    }
    return { ...s, id: fresh ? uid() : s.id, pts, size: s.size * sc };
  }
  private xformObj(o: PageObject, ox: number, oy: number, dx: number, dy: number, sc: number, fresh = false): PageObject {
    return { ...o, id: fresh ? uid() : o.id, x: ox + (o.x - ox) * sc + dx, y: oy + (o.y - oy) * sc + dy, w: o.w * sc, h: o.h * sc, font: o.font ? o.font * sc : o.font };
  }
  private idsInside(poly: Pt[]): Set<string> {
    const ids = new Set<string>();
    for (const s of this.doc.strokes) if (this.editable(s) && shareInside(s.pts, poly) >= 0.5) ids.add(s.id);
    for (const o of this.doc.objects) if (this.editable(o) && pointInPoly(o.x + o.w / 2, o.y + o.h / 2, poly)) ids.add(o.id);
    return ids;
  }
  private rawBox(ids: Set<string>): Box | null {
    const boxes = [
      ...this.doc.strokes.filter((s) => ids.has(s.id)).map((s) => bboxOf(s.pts)),
      ...this.doc.objects.filter((o) => ids.has(o.id)).map(objBox),
    ];
    return boxes.length ? boxes.reduce(unionBox) : null;
  }
  private selectionBox(): Box | null { return this.sel ? this.rawBox(this.sel.ids) : null; }
  private selectIds(ids: Set<string>) {
    const box = this.rawBox(ids);
    if (!box) return this.deselect();
    this.sel = { ids, box, dx: 0, dy: 0, sc: 1 };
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
  /** Bake a pending move/scale into the items (one history step). */
  private applySel() {
    const s = this.sel;
    if (!s || (s.dx === 0 && s.dy === 0 && s.sc === 1)) return;
    const strokes = this.doc.strokes.map((st) => (s.ids.has(st.id) ? this.xform(st, s.box.x0, s.box.y0, s.dx, s.dy, s.sc) : st));
    const objects = this.doc.objects.map((o) => (s.ids.has(o.id) ? this.xformObj(o, s.box.x0, s.box.y0, s.dx, s.dy, s.sc) : o));
    this.commit({ strokes, objects });
    this.sel = { ids: s.ids, box: this.rawBox(s.ids)!, dx: 0, dy: 0, sc: 1 };
  }
  private selScreenBox(): Box {
    const s = this.sel!, v = this.doc.view;
    const x0 = (s.box.x0 + s.dx) * v.s + v.x, y0 = (s.box.y0 + s.dy) * v.s + v.y;
    const pad = 8;
    return { x0: x0 - pad, y0: y0 - pad, x1: x0 + (s.box.x1 - s.box.x0) * s.sc * v.s + pad, y1: y0 + (s.box.y1 - s.box.y0) * s.sc * v.s + pad };
  }
  private copySel() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    clipboard = { strokes: this.doc.strokes.filter((s) => ids.has(s.id)), objects: this.doc.objects.filter((o) => ids.has(o.id)) };
    this.toast("Copied");
    this.bar.sync();
  }
  private deleteSel() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    this.sel = null;
    this.selbar.hidden = true;
    this.commit({ strokes: this.doc.strokes.filter((s) => !ids.has(s.id)), objects: this.doc.objects.filter((o) => !ids.has(o.id)) });
    this.queueOver();
  }
  private duplicateSel() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    const strokes = this.doc.strokes.filter((s) => ids.has(s.id)).map((s) => this.xform(s, 0, 0, 28, 28, 1, true));
    const objects = this.doc.objects.filter((o) => ids.has(o.id)).map((o) => this.xformObj(o, 0, 0, 28, 28, 1, true));
    this.commit({ strokes: [...this.doc.strokes, ...strokes], objects: [...this.doc.objects, ...objects] });
    this.selectIds(new Set([...strokes, ...objects].map((x) => x.id)));
  }
  private recolorSel() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids, c = this.prefs.color;
    this.commit({
      strokes: this.doc.strokes.map((s) => (ids.has(s.id) && !brushDef(s.brush).fixedColor ? { ...s, color: c } : s)),
      objects: this.doc.objects.map((o) => (ids.has(o.id) && (o.kind === "text" || o.kind === "check") ? { ...o, color: c } : o)),
    });
  }
  private toFront() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    this.commit({
      strokes: [...this.doc.strokes.filter((s) => !ids.has(s.id)), ...this.doc.strokes.filter((s) => ids.has(s.id))],
      objects: [...this.doc.objects.filter((o) => !ids.has(o.id)), ...this.doc.objects.filter((o) => ids.has(o.id))],
    });
  }
  private straightenSel() {
    if (!this.sel) return;
    this.applySel();
    const ids = this.sel.ids;
    let n = 0;
    const strokes = this.doc.strokes.map((s) => {
      if (!ids.has(s.id)) return s;
      const clean = cleanUp(recognizeShape(this.strokePoly(s)), { brush: s.brush, color: s.color, color2: s.color2, size: s.size, layer: s.layer });
      if (!clean) return s;
      n++;
      return { ...clean, id: s.id, fill: s.fill };
    });
    if (!n) return this.toast("No shapes recognized");
    this.commit({ strokes });
    this.selectIds(ids);
  }
  private buildSelbar() {
    const items: [string, string, () => void][] = [
      ["Duplicate", "duplicate", () => this.duplicateSel()],
      ["Copy", "copy", () => this.copySel()],
      ["Cut", "cut", () => { this.copySel(); this.deleteSel(); }],
      ["Recolor with current color", "recolor", () => this.recolorSel()],
      ["Clean up into shapes", "wand", () => this.straightenSel()],
      ["Convert handwriting to text", "translate", () => this.el.dispatchEvent(new CustomEvent("ink-ocr", { bubbles: true }))],
      ["Play the recording from when this was written", "play", () => { const t = this.selTime(); if (t !== null) this.el.dispatchEvent(new CustomEvent("ink-playfrom", { bubbles: true, detail: { t } })); }],
      ["Bring to front", "front", () => this.toFront()],
      ["Move to layer", "layers", () => this.bar.openLayersFor()],
      ["Delete", "trash", () => this.deleteSel()],
      ["Done", "check", () => this.deselect()],
    ];
    for (const [title, label, fn] of items) {
      const b = document.createElement("button");
      b.title = title; b.innerHTML = icon(label, 19);
      if (label === "trash") b.className = "danger";
      if (label === "check") b.className = "done";
      if (label === "play") b.className = "playfrom";
      b.addEventListener("pointerdown", (e) => e.stopPropagation());
      b.addEventListener("click", fn);
      this.selbar.appendChild(b);
    }
  }
  /** Earliest drawing time of the selected strokes that a recording covers, or null. */
  private selTime(): number | null {
    if (!this.sel || !this.audioSpans.length) return null;
    let best: number | null = null;
    for (const s of this.doc.strokes) {
      if (!this.sel.ids.has(s.id) || s.t === undefined) continue;
      if (this.audioSpans.some(([a, b]) => s.t! >= a && s.t! <= b) && (best === null || s.t < best)) best = s.t;
    }
    return best;
  }
  private placeSelbar(b: Box) {
    const bar = this.selbar;
    const pf = bar.querySelector<HTMLElement>(".playfrom");
    if (pf) pf.hidden = this.selTime() === null;
    bar.hidden = false;
    const w = this.stage.clientWidth;
    const bw = bar.offsetWidth || 320;
    bar.style.left = `${clamp((b.x0 + b.x1) / 2 - bw / 2, 8, w - bw - 8)}px`;
    bar.style.top = `${Math.max(b.y0 - 54, 8)}px`;
  }
}
