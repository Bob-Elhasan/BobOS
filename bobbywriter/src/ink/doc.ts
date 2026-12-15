import { drawStroke, paperColor, type Stroke } from "./brushes";
import { bboxOf, boxesOverlap, unionBox, type Box } from "./geometry";
import { imageFor } from "./images";
import { drawTemplate, type Template } from "./templates";

export type Bg = "blank" | "ruled" | "grid" | "dots";
export type Paper = "cream" | "white" | "legal" | "gray" | "kraft" | "mint" | "blush" | "sky" | "lavender" | "black" | "slate" | "navy" | "forest";
/** infinite: endless 2D canvas. paged: separate sheets. endless: one sheet-wide column that grows as you write. */
export type Layout = "infinite" | "paged" | "endless";
export type Flow = "vertical" | "horizontal";

export interface Sheet {
  id: string; w: number; h: number; template: Template;
  /** Blob id of a PDF page render. */
  pdf?: string;
  /** Page format id and orientation, for the page setup UI. */
  format?: string;
  landscape?: boolean;
  /** Endless layout: the format's height; the column grows in steps of this. */
  unit?: number;
}
export interface Layer { id: string; name: string; visible: boolean; locked: boolean }
export type ObjKind = "text" | "image" | "sticker" | "check" | "sticky";
export interface PageObject {
  id: string;
  kind: ObjKind;
  x: number; y: number; w: number; h: number;
  layer?: string;
  text?: string;
  color?: string;
  font?: number;
  blob?: string;
  t?: number;
  /** Checkbox state. */
  checked?: boolean;
}

export interface InkDoc {
  strokes: Stroke[];
  objects: PageObject[];
  layers: Layer[];
  activeLayer: string;
  view: { x: number; y: number; s: number };
  bg: Bg;
  paper: Paper;
  layout: Layout;
  /** Paged layout: pages stacked top to bottom (vertical) or side by side (horizontal). */
  flow?: Flow;
  sheets: Sheet[];
  locked: boolean;
}

export const PAPERS: Record<Paper, { bg: string; line: string; accent: string; dark: boolean; name: string }> = {
  cream: { bg: "#fbf8f0", line: "rgba(30,58,102,0.17)", accent: "rgba(179,38,58,0.45)", dark: false, name: "Cream" },
  white: { bg: "#ffffff", line: "rgba(30,58,102,0.16)", accent: "rgba(179,38,58,0.4)", dark: false, name: "White" },
  legal: { bg: "#fff4a8", line: "rgba(160,70,50,0.25)", accent: "rgba(179,38,58,0.5)", dark: false, name: "Legal" },
  gray: { bg: "#f1f2f4", line: "rgba(40,48,64,0.16)", accent: "rgba(58,112,184,0.45)", dark: false, name: "Fog" },
  kraft: { bg: "#e4d3b3", line: "rgba(96,64,28,0.22)", accent: "rgba(150,40,30,0.45)", dark: false, name: "Kraft" },
  mint: { bg: "#eaf6ef", line: "rgba(30,96,70,0.18)", accent: "rgba(30,120,90,0.45)", dark: false, name: "Mint" },
  blush: { bg: "#fbecec", line: "rgba(120,50,60,0.17)", accent: "rgba(190,60,90,0.45)", dark: false, name: "Blush" },
  sky: { bg: "#e9f2fc", line: "rgba(30,70,130,0.17)", accent: "rgba(40,100,200,0.45)", dark: false, name: "Sky" },
  lavender: { bg: "#f1edfa", line: "rgba(80,60,140,0.17)", accent: "rgba(120,80,200,0.45)", dark: false, name: "Lavender" },
  black: { bg: "#14161b", line: "rgba(255,255,255,0.13)", accent: "rgba(143,182,255,0.5)", dark: true, name: "Black" },
  slate: { bg: "#232a33", line: "rgba(255,255,255,0.12)", accent: "rgba(120,200,255,0.45)", dark: true, name: "Slate" },
  navy: { bg: "#101c33", line: "rgba(160,190,255,0.15)", accent: "rgba(255,200,120,0.45)", dark: true, name: "Navy" },
  forest: { bg: "#14241d", line: "rgba(190,240,210,0.13)", accent: "rgba(255,210,140,0.42)", dark: true, name: "Chalkboard" },
};

export const GRID = 32;
export const SHEET_GAP = 40;
/** Page formats, portrait, in millimetres. Page units are CSS pixels (96 per inch). */
export interface PageFormat { id: string; name: string; group: string; mm: [number, number] }
export const FORMATS: PageFormat[] = [
  { id: "a3", name: "A3", group: "Paper", mm: [297, 420] },
  { id: "a4", name: "A4", group: "Paper", mm: [210, 297] },
  { id: "a5", name: "A5", group: "Paper", mm: [148, 210] },
  { id: "a6", name: "A6", group: "Paper", mm: [105, 148] },
  { id: "b5", name: "B5", group: "Paper", mm: [176, 250] },
  { id: "letter", name: "US Letter", group: "Paper", mm: [215.9, 279.4] },
  { id: "legal", name: "US Legal", group: "Paper", mm: [215.9, 355.6] },
  { id: "tabloid", name: "Tabloid", group: "Paper", mm: [279.4, 431.8] },
  { id: "executive", name: "Executive", group: "Paper", mm: [184.2, 266.7] },
  { id: "index", name: "Index card 3×5", group: "Paper", mm: [76.2, 127] },
  { id: "square", name: "Square", group: "Paper", mm: [210, 210] },
  { id: "tablet", name: "Tablet 3:2", group: "Screen", mm: [200, 300] },
  { id: "wide", name: "Tablet 16:10", group: "Screen", mm: [200, 320] },
  { id: "slide", name: "Slide 16:9", group: "Screen", mm: [190.5, 338.7] },
  { id: "phone", name: "Phone", group: "Screen", mm: [140, 303] },
  { id: "custom", name: "Custom", group: "Custom", mm: [210, 297] },
];
export const PX_PER_MM = 96 / 25.4;
export function sizeFor(format: string, landscape: boolean, custom?: [number, number]): { w: number; h: number } {
  const f = FORMATS.find((x) => x.id === format) ?? FORMATS[1];
  const [a, b] = f.id === "custom" && custom ? custom : f.mm;
  const w = Math.round(Math.max(30, a) * PX_PER_MM), h = Math.round(Math.max(30, b) * PX_PER_MM);
  return landscape ? { w: h, h: w } : { w, h };
}
export const formatName = (s: Sheet) => {
  const f = FORMATS.find((x) => x.id === s.format);
  if (s.pdf) return "PDF page";
  if (!f) return `${Math.round(s.w / PX_PER_MM)} × ${Math.round((s.unit ?? s.h) / PX_PER_MM)} mm`;
  return f.name + (s.landscape ? " landscape" : "");
};
/** Kept for older callers: the portrait formats as pixel sizes. */
export const SHEET_SIZES = FORMATS.filter((f) => f.id !== "custom").map((f) => ({ id: f.id, name: f.name, ...sizeFor(f.id, false) }));

const sid = () => Math.random().toString(36).slice(2, 10);
export const DEFAULT_LAYER = "L1";

export const newSheet = (w = 794, h = 1123, template: Template = "ruled"): Sheet => ({ id: sid(), w, h, template });

export interface PageSetup { format: string; landscape: boolean; template: Template; custom?: [number, number] }
export const DEFAULT_SETUP: PageSetup = { format: "a4", landscape: false, template: "ruled" };
/** A sheet for paged mode, or the starting column for endless mode. */
export function sheetFrom(setup: PageSetup, endless = false): Sheet {
  const { w, h } = sizeFor(setup.format, setup.landscape, setup.custom);
  return { ...newSheet(w, h, setup.template), format: setup.format, landscape: setup.landscape, ...(endless ? { unit: h } : {}) };
}

export const newInkDoc = (layout: Layout = "infinite", setup: PageSetup = DEFAULT_SETUP, flow: Flow = "vertical"): InkDoc => ({
  strokes: [], objects: [], layers: [{ id: DEFAULT_LAYER, name: "Layer 1", visible: true, locked: false }],
  activeLayer: DEFAULT_LAYER, view: { x: 40, y: 40, s: 1 }, bg: "ruled", paper: "cream",
  layout, flow, sheets: layout === "infinite" ? [] : [sheetFrom(setup, layout === "endless")], locked: false,
});

/** True when the page draws on sheets (paged or endless). */
export const hasSheets = (doc: Pick<InkDoc, "layout">) => doc.layout !== "infinite";

export function normalizeInk(d: Partial<InkDoc> | undefined): InkDoc {
  const base = newInkDoc(d?.layout ?? "infinite");
  const doc = { ...base, ...d } as InkDoc;
  if (!doc.layers?.length) doc.layers = base.layers;
  if (!doc.layers.some((l) => l.id === doc.activeLayer)) doc.activeLayer = doc.layers[0].id;
  doc.objects ??= [];
  doc.sheets ??= [];
  doc.flow ??= "vertical";
  if (doc.layout === "paged" && !doc.sheets.length) doc.sheets = [sheetFrom(DEFAULT_SETUP)];
  if (doc.layout === "endless") {
    const first = doc.sheets[0] ?? sheetFrom(DEFAULT_SETUP, true);
    doc.sheets = fitEndless(doc, [{ ...first, unit: first.unit ?? first.h }]);
  }
  return doc;
}

export const layerOf = (doc: InkDoc, item: { layer?: string }) => item.layer && doc.layers.some((l) => l.id === item.layer) ? item.layer : doc.layers[0].id;

export interface SheetRect { sheet: Sheet; x: number; y: number; w: number; h: number }
const horizontal = (doc: Pick<InkDoc, "layout" | "flow">) => doc.layout === "paged" && doc.flow === "horizontal";

/** Sheet rectangles. Vertical: stacked top to bottom, centered on x = 0. Horizontal: side by side from x = 0, tops at y = 0. */
export function sheetRects(doc: Pick<InkDoc, "layout" | "flow" | "sheets">): SheetRect[] {
  let at = 0;
  const side = horizontal(doc);
  return doc.sheets.map((sheet) => {
    const r = side ? { sheet, x: at, y: 0, w: sheet.w, h: sheet.h } : { sheet, x: -sheet.w / 2, y: at, w: sheet.w, h: sheet.h };
    at += (side ? sheet.w : sheet.h) + SHEET_GAP;
    return r;
  });
}

/** Which sheet a box belongs to: the one its center falls in, counting half the gap on each side. -1 if none. */
export function sheetIndexAt(doc: Pick<InkDoc, "layout" | "flow">, rects: SheetRect[], b: Box): number {
  const side = horizontal(doc);
  const c = side ? (b.x0 + b.x1) / 2 : (b.y0 + b.y1) / 2;
  const g = SHEET_GAP / 2;
  return rects.findIndex((r) => (side ? c >= r.x - g && c < r.x + r.w + g : c >= r.y - g && c < r.y + r.h + g));
}

/** Endless layout: grow or shrink the column so there is always at least half a page of room below the content. */
export function fitEndless(doc: Pick<InkDoc, "strokes" | "objects">, sheets: Sheet[]): Sheet[] {
  const col = sheets[0];
  if (!col) return sheets;
  const unit = col.unit ?? col.h;
  const box = contentBox(doc);
  const used = box ? Math.max(0, box.y1) : 0;
  const h = Math.max(unit, Math.ceil((used + unit * 0.5) / unit) * unit);
  return h === col.h ? sheets : [{ ...col, h, unit }, ...sheets.slice(1)];
}

const boxCache = new WeakMap<Stroke, Box>();
/** Stroke bounds padded for its width and any glow. */
export function strokeBox(s: Stroke): Box {
  let b = boxCache.get(s);
  if (!b) {
    const raw = bboxOf(s.pts);
    const pad = s.size * (s.brush === "neon" || s.brush === "spray" || s.brush === "watercolor" ? 3 : 1.6);
    b = { x0: raw.x0 - pad, y0: raw.y0 - pad, x1: raw.x1 + pad, y1: raw.y1 + pad };
    boxCache.set(s, b);
  }
  return b;
}
export const objBox = (o: PageObject): Box => ({ x0: o.x, y0: o.y, x1: o.x + o.w, y1: o.y + o.h });

export function contentBox(doc: Pick<InkDoc, "strokes" | "objects">): Box | null {
  let box: Box | null = null;
  for (const s of doc.strokes) box = box ? unionBox(box, strokeBox(s)) : strokeBox(s);
  for (const o of doc.objects) box = box ? unionBox(box, objBox(o)) : objBox(o);
  return box;
}

/** Wrap text into lines that fit a width. */
export function wrapText(ctx: CanvasRenderingContext2D, text: string, width: number): string[] {
  const out: string[] = [];
  for (const para of text.split("\n")) {
    const words = para.split(/(\s+)/);
    let line = "";
    for (const w of words) {
      const test = line + w;
      if (ctx.measureText(test).width > width && line.trim()) { out.push(line.trimEnd()); line = w.trimStart(); }
      else line = test;
    }
    out.push(line);
  }
  return out;
}

export const textFont = (size: number) => `${size}px system-ui, -apple-system, "Segoe UI", Roboto, "Noto Naskh Arabic", sans-serif`;

export const STICKY_COLORS: { id: string; name: string; fill: string; edge: string }[] = [
  { id: "yellow", name: "Lemon", fill: "#ffe680", edge: "#f0c83c" },
  { id: "pink", name: "Rose", fill: "#ffc4d6", edge: "#f294b2" },
  { id: "blue", name: "Sky", fill: "#c2e2ff", edge: "#8cc0f2" },
  { id: "green", name: "Mint", fill: "#c9efc4", edge: "#93d38b" },
  { id: "orange", name: "Peach", fill: "#ffd3ad", edge: "#f5a96a" },
  { id: "violet", name: "Lilac", fill: "#ded3ff", edge: "#b9a4f5" },
];
export const stickyColor = (id?: string) => STICKY_COLORS.find((c) => c.id === id) ?? STICKY_COLORS[0];
export const STICKY_PAD = 14;
export const STICKY_INK = "#2a2a2e";

/** A paper sticky note: stays paper-colored on dark pages, like the real thing. */
export function drawSticky(ctx: CanvasRenderingContext2D, o: PageObject) {
  const c = stickyColor(o.color);
  const fold = Math.min(o.w, o.h) * 0.12;
  ctx.save();
  ctx.shadowColor = "rgba(15,23,42,0.18)"; ctx.shadowBlur = 12; ctx.shadowOffsetY = 4;
  ctx.beginPath();
  ctx.moveTo(o.x + 3, o.y);
  ctx.lineTo(o.x + o.w - 3, o.y);
  ctx.quadraticCurveTo(o.x + o.w, o.y, o.x + o.w, o.y + 3);
  ctx.lineTo(o.x + o.w, o.y + o.h - fold);
  ctx.lineTo(o.x + o.w - fold, o.y + o.h);
  ctx.lineTo(o.x + 3, o.y + o.h);
  ctx.quadraticCurveTo(o.x, o.y + o.h, o.x, o.y + o.h - 3);
  ctx.lineTo(o.x, o.y + 3);
  ctx.quadraticCurveTo(o.x, o.y, o.x + 3, o.y);
  ctx.closePath();
  ctx.fillStyle = c.fill; ctx.fill();
  ctx.shadowColor = "transparent";
  // Adhesive strip: a slightly deeper band across the top.
  ctx.save(); ctx.clip();
  ctx.fillStyle = c.edge; ctx.globalAlpha = 0.28; ctx.fillRect(o.x, o.y, o.w, Math.min(18, o.h * 0.12));
  ctx.restore();
  // Folded corner.
  ctx.beginPath();
  ctx.moveTo(o.x + o.w, o.y + o.h - fold); ctx.lineTo(o.x + o.w - fold, o.y + o.h - fold); ctx.lineTo(o.x + o.w - fold, o.y + o.h); ctx.closePath();
  ctx.fillStyle = c.edge; ctx.fill();
  if (o.text) {
    const f = o.font ?? 18;
    ctx.font = textFont(f);
    ctx.fillStyle = STICKY_INK;
    ctx.textBaseline = "top";
    const rtl = /[\u0590-\u08ff]/.test(o.text);
    ctx.direction = rtl ? "rtl" : "ltr";
    ctx.textAlign = rtl ? "right" : "left";
    const lines = wrapText(ctx, o.text, o.w - STICKY_PAD * 2);
    const max = Math.floor((o.h - STICKY_PAD * 2) / (f * 1.35));
    lines.slice(0, Math.max(1, max)).forEach((l, i) => ctx.fillText(l, rtl ? o.x + o.w - STICKY_PAD : o.x + STICKY_PAD, o.y + STICKY_PAD + i * f * 1.35));
  }
  ctx.restore();
}

/** A hand-sized checkbox: rounded square, filled with a check mark when ticked. */
export function drawCheck(ctx: CanvasRenderingContext2D, o: PageObject, dark: boolean) {
  const col = paperColor(o.color ?? (dark ? "#e9ecf2" : "#14213d"), dark);
  const s = Math.min(o.w, o.h), x = o.x + (o.w - s) / 2, y = o.y + (o.h - s) / 2, r = s * 0.22;
  ctx.save();
  ctx.lineWidth = Math.max(1.6, s * 0.08);
  ctx.lineJoin = "round"; ctx.lineCap = "round";
  ctx.beginPath();
  ctx.roundRect(x, y, s, s, r);
  if (o.checked) {
    ctx.fillStyle = col; ctx.fill();
    ctx.strokeStyle = dark ? "#14161b" : "#ffffff";
    ctx.lineWidth = Math.max(2, s * 0.13);
    ctx.beginPath();
    ctx.moveTo(x + s * 0.26, y + s * 0.53);
    ctx.lineTo(x + s * 0.43, y + s * 0.7);
    ctx.lineTo(x + s * 0.75, y + s * 0.32);
    ctx.stroke();
  } else {
    ctx.strokeStyle = col; ctx.stroke();
  }
  ctx.restore();
}

export function drawObject(ctx: CanvasRenderingContext2D, o: PageObject, dark: boolean) {
  if (o.kind === "image") {
    const img = o.blob ? imageFor(o.blob) : undefined;
    if (img) ctx.drawImage(img, o.x, o.y, o.w, o.h);
    else { ctx.fillStyle = "rgba(58,112,184,0.12)"; ctx.fillRect(o.x, o.y, o.w, o.h); }
  } else if (o.kind === "check") {
    drawCheck(ctx, o, dark);
  } else if (o.kind === "sticky") {
    drawSticky(ctx, o);
  } else if (o.kind === "sticker") {
    ctx.save();
    ctx.font = textFont(o.h * 0.82);
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    ctx.fillText(o.text ?? "⭐", o.x + o.w / 2, o.y + o.h / 2 + o.h * 0.04);
    ctx.restore();
  } else {
    const f = o.font ?? 20;
    ctx.save();
    ctx.font = textFont(f);
    ctx.fillStyle = o.color ?? (dark ? "#ffffff" : "#14213d");
    ctx.textBaseline = "top";
    const rtl = /[֐-ࣿ]/.test(o.text ?? "");
    ctx.direction = rtl ? "rtl" : "ltr";
    ctx.textAlign = rtl ? "right" : "left";
    const lines = wrapText(ctx, o.text ?? "", o.w);
    lines.forEach((l, i) => ctx.fillText(l, rtl ? o.x + o.w : o.x, o.y + i * f * 1.35));
    ctx.restore();
  }
}

export interface SceneOpts {
  scale: number;
  vp?: Box;
  hide?: Set<string>;
  /** Fade strokes drawn after this time (audio replay). */
  replayFrom?: number;
  replayT?: number | null;
  sheetShadow?: boolean;
}

/** Draw the whole page: sheets (paged mode), then each visible layer's objects and strokes. */
export function renderScene(ctx: CanvasRenderingContext2D, doc: InkDoc, o: SceneOpts) {
  const paper = PAPERS[doc.paper];
  if (hasSheets(doc)) {
    for (const r of sheetRects(doc)) {
      if (o.vp && !boxesOverlap({ x0: r.x, y0: r.y, x1: r.x + r.w, y1: r.y + r.h }, o.vp)) continue;
      ctx.fillStyle = paper.bg;
      if (o.sheetShadow !== false) {
        // Soft paper shadow; blur is in device pixels, so it stays the same at any zoom.
        ctx.save();
        ctx.shadowColor = "rgba(15,23,42,0.16)";
        ctx.shadowBlur = 14;
        ctx.shadowOffsetY = 3;
        ctx.fillRect(r.x, r.y, r.w, r.h);
        ctx.restore();
      }
      ctx.fillRect(r.x, r.y, r.w, r.h);
      const img = r.sheet.pdf ? imageFor(r.sheet.pdf) : undefined;
      if (img) ctx.drawImage(img, r.x, r.y, r.w, r.h);
      else drawTemplate(ctx, r.sheet.template, r.x, r.y, r.w, r.h, paper.line, paper.accent);
    }
  }
  const replay = o.replayT != null;
  for (const layer of doc.layers) {
    if (!layer.visible) continue;
    for (const ob of doc.objects) {
      if (layerOf(doc, ob) !== layer.id || o.hide?.has(ob.id)) continue;
      if (o.vp && !boxesOverlap(objBox(ob), o.vp)) continue;
      drawObject(ctx, ob, paper.dark);
    }
    for (const s of doc.strokes) {
      if (layerOf(doc, s) !== layer.id || o.hide?.has(s.id)) continue;
      if (o.vp && !boxesOverlap(strokeBox(s), o.vp)) continue;
      const faded = replay && s.t != null && s.t >= (o.replayFrom ?? 0) && s.t > o.replayT!;
      if (faded) { ctx.save(); ctx.globalAlpha = 0.18; }
      drawStroke(ctx, s, { scale: o.scale, dark: paper.dark });
      if (faded) ctx.restore();
    }
  }
}

/** Fit a region of the page into a w x h canvas. Region defaults to the content (or all sheets). */
export function renderToCanvas(doc: InkDoc, w: number, h: number, margin: number, maxScale = 2, region?: Box): HTMLCanvasElement {
  const c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  const ctx = c.getContext("2d")!;
  const paper = PAPERS[doc.paper];
  ctx.fillStyle = hasSheets(doc) && !region ? "#e7e9ee" : paper.bg;
  ctx.fillRect(0, 0, w, h);
  let box = region ?? null;
  if (!box && hasSheets(doc)) {
    const first = sheetRects(doc)[0];
    // Endless columns get long; a preview shows their first page-height.
    const fh = first ? Math.min(first.h, first.sheet.unit ?? first.h) : 0;
    if (first) box = { x0: first.x, y0: first.y, x1: first.x + first.w, y1: first.y + fh };
  }
  box ??= contentBox(doc);
  if (!box) return c;
  const bw = Math.max(box.x1 - box.x0, 1), bh = Math.max(box.y1 - box.y0, 1);
  const s = Math.min((w - margin * 2) / bw, (h - margin * 2) / bh, maxScale);
  ctx.translate((w - bw * s) / 2 - box.x0 * s, (h - bh * s) / 2 - box.y0 * s);
  ctx.scale(s, s);
  if (region) {
    ctx.beginPath();
    ctx.rect(region.x0, region.y0, region.x1 - region.x0, region.y1 - region.y0);
    ctx.clip();
  }
  renderScene(ctx, doc, { scale: s, sheetShadow: false });
  return c;
}

const thumbs = new Map<string, string>();
export function inkThumb(key: string, doc: InkDoc): string {
  let url = thumbs.get(key);
  if (!url) {
    url = renderToCanvas(doc, 160, 110, 10, 1).toDataURL("image/png");
    thumbs.set(key, url);
  }
  return url;
}

/** Ids of all blobs a page needs (images and PDF renders). */
export function blobIds(doc: InkDoc): string[] {
  return [...doc.objects.map((o) => o.blob), ...doc.sheets.map((s) => s.pdf)].filter((x): x is string => !!x);
}
