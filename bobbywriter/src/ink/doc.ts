import { drawStroke, type Stroke } from "./brushes";
import { bboxOf, unionBox, type Box } from "./geometry";

export type Bg = "blank" | "ruled" | "grid" | "dots";
export type Paper = "cream" | "white" | "legal" | "black";

export interface InkDoc {
  strokes: Stroke[];
  view: { x: number; y: number; s: number };
  bg: Bg;
  paper: Paper;
}

export const PAPERS: Record<Paper, { bg: string; line: string; dark: boolean; name: string }> = {
  cream: { bg: "#fbf8f0", line: "rgba(30,58,102,0.17)", dark: false, name: "Cream" },
  white: { bg: "#ffffff", line: "rgba(30,58,102,0.16)", dark: false, name: "White" },
  legal: { bg: "#fff4a8", line: "rgba(160,70,50,0.25)", dark: false, name: "Legal" },
  black: { bg: "#14161b", line: "rgba(255,255,255,0.13)", dark: true, name: "Black" },
};

export const GRID = 32;

export const newInkDoc = (): InkDoc => ({ strokes: [], view: { x: 40, y: 40, s: 1 }, bg: "ruled", paper: "cream" });

export function normalizeInk(d: Partial<InkDoc> | undefined): InkDoc {
  const base = newInkDoc();
  return {
    strokes: d?.strokes ?? base.strokes,
    view: d?.view ?? base.view,
    bg: d?.bg ?? base.bg,
    paper: d?.paper ?? base.paper,
  };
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

export function contentBox(strokes: Stroke[]): Box | null {
  let box: Box | null = null;
  for (const s of strokes) box = box ? unionBox(box, strokeBox(s)) : strokeBox(s);
  return box;
}

/** Draw strokes fitted into a w x h canvas; used for list thumbnails and PNG export. */
export function renderToCanvas(doc: InkDoc, w: number, h: number, margin: number, maxScale = 2): HTMLCanvasElement {
  const c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  const ctx = c.getContext("2d")!;
  const paper = PAPERS[doc.paper];
  ctx.fillStyle = paper.bg;
  ctx.fillRect(0, 0, w, h);
  const box = contentBox(doc.strokes);
  if (!box) return c;
  const bw = Math.max(box.x1 - box.x0, 1), bh = Math.max(box.y1 - box.y0, 1);
  const s = Math.min((w - margin * 2) / bw, (h - margin * 2) / bh, maxScale);
  ctx.translate((w - bw * s) / 2 - box.x0 * s, (h - bh * s) / 2 - box.y0 * s);
  ctx.scale(s, s);
  for (const st of doc.strokes) drawStroke(ctx, st, { scale: s, dark: paper.dark });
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
