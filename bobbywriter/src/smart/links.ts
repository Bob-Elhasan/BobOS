// Smart-notes helpers with no DOM: [[wiki links]], backlinks, search snippets
// and grouping ink into blocks for the handwriting index.
import type { Stroke } from "../ink/brushes";
import { sheetRects, strokeBox, type InkDoc } from "../ink/doc";

const LINK = /\[\[([^\[\]\n]{1,120})\]\]/g;

/** Titles linked from a note body, as written (trimmed). */
export function wikiLinks(body: string): string[] {
  const out: string[] = [];
  for (const m of body.matchAll(LINK)) {
    const t = m[1].trim();
    if (t && !out.some((x) => x.toLowerCase() === t.toLowerCase())) out.push(t);
  }
  return out;
}

export const sameTitle = (a: string, b: string) => a.trim().toLowerCase() === b.trim().toLowerCase();

/** The [[partial link]] being typed just before the caret, or null. */
export function openLinkAt(text: string, caret: number): { start: number; query: string } | null {
  const before = text.slice(0, caret);
  const m = /\[\[([^\[\]\n]{0,120})$/.exec(before);
  return m ? { start: m.index, query: m[1] } : null;
}

/** Replace the open [[partial at start..caret with a complete link. Returns new text and caret. */
export function completeLink(text: string, start: number, caret: number, title: string): { text: string; caret: number } {
  const rest = text.slice(caret).replace(/^[^\[\]\n]*\]\]/, "");
  const ins = `[[${title}]]`;
  return { text: text.slice(0, start) + ins + rest, caret: start + ins.length };
}

/** Rank titles for a typed query: prefix matches first, then contains. */
export function suggestTitles(titles: string[], query: string, max = 6): string[] {
  const q = query.trim().toLowerCase();
  const seen = new Set<string>();
  const uniq = titles.filter((t) => t.trim() && !seen.has(t.toLowerCase()) && seen.add(t.toLowerCase()));
  if (!q) return uniq.slice(0, max);
  const pre = uniq.filter((t) => t.toLowerCase().startsWith(q));
  const mid = uniq.filter((t) => !t.toLowerCase().startsWith(q) && t.toLowerCase().includes(q));
  return [...pre, ...mid].slice(0, max);
}

/** A short excerpt around the first match of q in text. */
export function snippet(text: string, q: string, radius = 42): { before: string; match: string; after: string } | null {
  const query = q.trim().toLowerCase();
  if (!query) return null;
  const flat = text.replace(/\s+/g, " ");
  const i = flat.toLowerCase().indexOf(query);
  if (i < 0) return null;
  const a = Math.max(0, i - radius), b = Math.min(flat.length, i + query.length + radius);
  return {
    before: (a > 0 ? "…" : "") + flat.slice(a, i),
    match: flat.slice(i, i + query.length),
    after: flat.slice(i + query.length, b) + (b < flat.length ? "…" : ""),
  };
}

/** First useful line of recognized text, for a page title. */
export function firstLine(text: string | undefined, max = 60): string {
  for (const l of (text ?? "").split("\n")) {
    const t = l.trim();
    if (t.length >= 2) return t.length > max ? t.slice(0, max - 1) + "…" : t;
  }
  return "";
}

/* ---------- handwriting index ---------- */

/** Brushes that are writing, not highlighting or decoration. */
const SKIP = new Set(["highlighter", "spray", "watercolor"]);

/** Cheap fingerprint of the ink, to know when a page needs indexing again. */
export function inkKey(doc: Pick<InkDoc, "strokes">): string {
  let h = 0;
  for (const s of doc.strokes) for (let i = 0; i < s.id.length; i++) h = (h * 31 + s.id.charCodeAt(i)) | 0;
  return `${doc.strokes.length}:${h}`;
}

/** Writing strokes grouped by sheet (paged layouts) in reading order, or one group. */
export function strokeGroups(doc: Pick<InkDoc, "strokes" | "layout" | "flow" | "sheets">, max = 4000): Stroke[][] {
  const writing = doc.strokes.filter((s) => !SKIP.has(s.brush) && !s.fill && s.pts.length >= 6).slice(0, max);
  if (doc.layout !== "paged" || !doc.sheets?.length) return writing.length ? [writing] : [];
  const rects = sheetRects(doc);
  const groups: Stroke[][] = rects.map(() => []);
  for (const s of writing) {
    const b = strokeBox(s);
    const cx = (b.x0 + b.x1) / 2, cy = (b.y0 + b.y1) / 2;
    let k = rects.findIndex((r) => cx >= r.x && cx <= r.x + r.w && cy >= r.y && cy <= r.y + r.h);
    if (k < 0) k = 0;
    groups[k].push(s);
  }
  return groups.filter((g) => g.length);
}
