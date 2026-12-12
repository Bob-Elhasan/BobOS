import { drawStroke, type Stroke } from "./brushes";
import { bboxOf, boxesOverlap, unionBox, type Box } from "./geometry";
import { imageFor } from "./images";
import { drawTemplate, type Template } from "./templates";

export type Bg = "blank" | "ruled" | "grid" | "dots";
export type Paper = "cream" | "white" | "legal" | "black";
export type Layout = "infinite" | "paged";

export interface Sheet { id: string; w: number; h: number; template: Template; /** Blob id of a PDF page render. */ pdf?: string }
export interface Layer { id: string; name: string; visible: boolean; locked: boolean }
export type ObjKind = "text" | "image" | "sticker";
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
  sheets: Sheet[];
  locked: boolean;
}

export const PAPERS: Record<Paper, { bg: string; line: string; accent: string; dark: boolean; name: string }> = {
  cream: { bg: "#fbf8f0", line: "rgba(30,58,102,0.17)", accent: "rgba(179,38,58,0.45)", dark: false, name: "Cream" },
  white: { bg: "#ffffff", line: "rgba(30,58,102,0.16)", accent: "rgba(179,38,58,0.4)", dark: false, name: "White" },
  legal: { bg: "#fff4a8", line: "rgba(160,70,50,0.25)", accent: "rgba(179,38,58,0.5)", dark: false, name: "Legal" },
  black: { bg: "#14161b", line: "rgba(255,255,255,0.13)", accent: "rgba(143,182,255,0.5)", dark: true, name: "Black" },
};

export const GRID = 32;
export const SHEET_GAP = 40;
export const SHEET_SIZES: { id: string; name: string; w: number; h: number }[] = [
  { id: "a4", name: "A4", w: 794, h: 1123 },
  { id: "letter", name: "Letter", w: 816, h: 1056 },
  { id: "a5", name: "A5", w: 559, h: 794 },
  { id: "a4l", name: "A4 landscape", w: 1123, h: 794 },
  { id: "square", name: "Square", w: 900, h: 900 },
];

const sid = () => Math.random().toString(36).slice(2, 10);
export const DEFAULT_LAYER = "L1";

export const newSheet = (w = 794, h = 1123, template: Template = "ruled"): Sheet => ({ id: sid(), w, h, template });

export const newInkDoc = (layout: Layout = "infinite"): InkDoc => ({
  strokes: [], objects: [], layers: [{ id: DEFAULT_LAYER, name: "Layer 1", visible: true, locked: false }],
  activeLayer: DEFAULT_LAYER, view: { x: 40, y: 40, s: 1 }, bg: "ruled", paper: "cream",
  layout, sheets: layout === "paged" ? [newSheet()] : [], locked: false,
});

export function normalizeInk(d: Partial<InkDoc> | undefined): InkDoc {
  const base = newInkDoc(d?.layout ?? "infinite");
  const doc = { ...base, ...d } as InkDoc;
  if (!doc.layers?.length) doc.layers = base.layers;
  if (!doc.layers.some((l) => l.id === doc.activeLayer)) doc.activeLayer = doc.layers[0].id;
  doc.objects ??= [];
  doc.sheets ??= [];
  if (doc.layout === "paged" && !doc.sheets.length) doc.sheets = [newSheet()];
  return doc;
}

export const layerOf = (doc: InkDoc, item: { layer?: string }) => item.layer && doc.layers.some((l) => l.id === item.layer) ? item.layer : doc.layers[0].id;

/** Sheet rectangles, stacked top to bottom and centered on x = 0. */
export function sheetRects(doc: InkDoc): { sheet: Sheet; x: number; y: number; w: number; h: number }[] {
  let y = 0;
  return doc.sheets.map((sheet) => {
    const r = { sheet, x: -sheet.w / 2, y, w: sheet.w, h: sheet.h };
    y += sheet.h + SHEET_GAP;
    return r;
  });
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

export function drawObject(ctx: CanvasRenderingContext2D, o: PageObject, dark: boolean) {
  if (o.kind === "image") {
    const img = o.blob ? imageFor(o.blob) : undefined;
    if (img) ctx.drawImage(img, o.x, o.y, o.w, o.h);
    else { ctx.fillStyle = "rgba(58,112,184,0.12)"; ctx.fillRect(o.x, o.y, o.w, o.h); }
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
  if (doc.layout === "paged") {
    for (const r of sheetRects(doc)) {
      if (o.vp && !boxesOverlap({ x0: r.x, y0: r.y, x1: r.x + r.w, y1: r.y + r.h }, o.vp)) continue;
      if (o.sheetShadow !== false) { ctx.fillStyle = "rgba(20,33,61,0.35)"; ctx.fillRect(r.x + 5, r.y + 5, r.w, r.h); }
      ctx.fillStyle = paper.bg;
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
  ctx.fillStyle = doc.layout === "paged" && !region ? "#dfe5ef" : paper.bg;
  ctx.fillRect(0, 0, w, h);
  let box = region ?? null;
  if (!box && doc.layout === "paged") {
    const rs = sheetRects(doc);
    const first = rs[0];
    if (first) box = { x0: first.x, y0: first.y, x1: first.x + first.w, y1: first.y + first.h };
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
