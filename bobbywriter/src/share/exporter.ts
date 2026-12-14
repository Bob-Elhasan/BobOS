// Turning pages into files to share: ink pages and text notes as PDF pages,
// whole notebooks as one PDF, text notes as Markdown.
import { blobIds, contentBox, renderToCanvas, sheetRects, normalizeInk, type InkDoc } from "../ink/doc";
import type { Box } from "../ink/geometry";
import { preloadImages } from "../ink/images";
import { buildPdf, canvasToJpeg } from "../ink/pdf";
import type { Note } from "../types";

export type PdfPage = Parameters<typeof buildPdf>[0][number];

/** File-safe version of a title. */
export const fileName = (title: string, ext: string) => `${(title.trim() || "BobbyWriter").replace(/[\\/:*?"<>|#\n\r]+/g, " ").replace(/\s+/g, " ").trim().slice(0, 80)}.${ext}`;

/** The regions of an ink page that become PDF pages. */
export function inkRegions(doc: InkDoc): Box[] {
  if (doc.layout === "paged") return sheetRects(doc).map((r) => ({ x0: r.x, y0: r.y, x1: r.x + r.w, y1: r.y + r.h }));
  if (doc.layout === "endless") {
    // Cut the column into pages of the chosen format, dropping trailing blank ones.
    const r = sheetRects(doc)[0];
    const unit = r.sheet.unit ?? r.h;
    const bottom = contentBox(doc)?.y1 ?? 0;
    const n = Math.max(1, Math.ceil(Math.min(r.h, bottom + 1) / unit));
    return Array.from({ length: n }, (_, i) => ({ x0: r.x, y0: i * unit, x1: r.x + r.w, y1: (i + 1) * unit }));
  }
  const b = contentBox(doc);
  return b ? [{ x0: b.x0 - 30, y0: b.y0 - 30, x1: b.x1 + 30, y1: b.y1 + 30 }] : [];
}

export async function inkPages(doc: InkDoc): Promise<PdfPage[]> {
  await preloadImages(blobIds(doc));
  const pages: PdfPage[] = [];
  for (const r of inkRegions(doc)) {
    const w = r.x1 - r.x0, h = r.y1 - r.y0;
    const sc = Math.min(2, 2400 / Math.max(w, h));
    const c = renderToCanvas(doc, Math.round(w * sc), Math.round(h * sc), 0, sc, r);
    pages.push({ jpeg: await canvasToJpeg(c), px: c.width, py: c.height, w: (w * 72) / 96, h: (h * 72) / 96 });
  }
  return pages;
}

const RTL = /[֐-ࣿ]/;
const FONT = 'system-ui, -apple-system, "Segoe UI", Roboto, "Noto Naskh Arabic", sans-serif';

/** Lay a text note out on A4 pages (Markdown headings, lists and checklists). */
export async function textPages(title: string, body: string): Promise<PdfPage[]> {
  const W = 794, H = 1123, M = 72, S = 2;
  type Line = { text: string; size: number; weight: number; indent: number; gap: number; color: string };
  const lines: Line[] = [];
  const src = body.split("\n");
  if (!/^#\s/.test(src[0] ?? "")) lines.push({ text: title, size: 26, weight: 700, indent: 0, gap: 14, color: "#1b2230" });
  let code = false;
  for (const raw of src) {
    if (/^```/.test(raw)) { code = !code; continue; }
    const h = /^(#{1,3})\s+(.*)$/.exec(raw);
    const task = /^\s*[-*]\s+\[( |x|X)\]\s+(.*)$/.exec(raw);
    const li = /^\s*([-*]|\d+[.)])\s+(.*)$/.exec(raw);
    const clean = (s: string) => s.replace(/\*\*([^*]+)\*\*/g, "$1").replace(/\[\[([^\]]+)\]\]/g, "$1").replace(/\[([^\]]+)\]\([^)]+\)/g, "$1").replace(/`([^`]+)`/g, "$1");
    if (code) lines.push({ text: raw, size: 13, weight: 400, indent: 12, gap: 2, color: "#334" });
    else if (h) lines.push({ text: clean(h[2]), size: [0, 26, 20, 17][h[1].length], weight: 700, indent: 0, gap: 12, color: "#1b2230" });
    else if (task) lines.push({ text: `${task[1] === " " ? "☐" : "☑"}  ${clean(task[2])}`, size: 15, weight: 400, indent: 8, gap: 4, color: task[1] === " " ? "#1b2230" : "#98a2b3" });
    else if (li) lines.push({ text: `${/\d/.test(li[1]) ? li[1] : "•"}  ${clean(li[2])}`, size: 15, weight: 400, indent: 8, gap: 4, color: "#1b2230" });
    else lines.push({ text: clean(raw.replace(/^>\s?/, "")), size: 15, weight: 400, indent: raw.startsWith(">") ? 16 : 0, gap: raw.trim() ? 4 : 6, color: raw.startsWith(">") ? "#667085" : "#1b2230" });
  }
  const pages: PdfPage[] = [];
  let c: HTMLCanvasElement | null = null, ctx: CanvasRenderingContext2D | null = null, y = 0;
  const flush = async () => { if (c) pages.push({ jpeg: await canvasToJpeg(c), px: c.width, py: c.height, w: (W * 72) / 96, h: (H * 72) / 96 }); };
  const newPage = async () => {
    await flush();
    c = document.createElement("canvas");
    c.width = W * S; c.height = H * S;
    ctx = c.getContext("2d")!;
    ctx.scale(S, S);
    ctx.fillStyle = "#fff"; ctx.fillRect(0, 0, W, H);
    ctx.textBaseline = "top";
    y = M;
  };
  await newPage();
  for (const l of lines) {
    const x = ctx!;
    x.font = `${l.weight} ${l.size}px ${FONT}`;
    x.direction = RTL.test(l.text) ? "rtl" : "ltr";
    const lh = Math.round(l.size * 1.5);
    const width = W - M * 2 - l.indent;
    const words = l.text.split(/(\s+)/);
    const wrapped: string[] = [];
    let cur = "";
    for (const w of words) {
      if (x.measureText(cur + w).width > width && cur.trim()) { wrapped.push(cur.trimEnd()); cur = w.trimStart(); }
      else cur += w;
    }
    wrapped.push(cur);
    y += l.gap;
    for (const t of wrapped) {
      if (y + lh > H - M) { await newPage(); x.font = `${l.weight} ${l.size}px ${FONT}`; }
      const rtl = RTL.test(t);
      ctx!.direction = rtl ? "rtl" : "ltr";
      ctx!.textAlign = rtl ? "right" : "left";
      ctx!.fillStyle = l.color;
      ctx!.font = `${l.weight} ${l.size}px ${FONT}`;
      ctx!.fillText(t, rtl ? W - M - l.indent : M + l.indent, y);
      y += lh;
    }
  }
  await flush();
  return pages;
}

export async function notePages(n: Note, title: string): Promise<PdfPage[]> {
  return n.kind === "ink" ? inkPages(normalizeInk(n.ink)) : textPages(title, n.body);
}

/** One PDF from several pages, in order. */
export async function pdfOf(notes: { note: Note; title: string }[], onProgress?: (i: number, n: number) => void): Promise<Blob> {
  const all: PdfPage[] = [];
  for (let i = 0; i < notes.length; i++) {
    onProgress?.(i + 1, notes.length);
    all.push(...(await notePages(notes[i].note, notes[i].title)));
  }
  if (!all.length) throw new Error("Nothing to export yet");
  return buildPdf(all);
}
