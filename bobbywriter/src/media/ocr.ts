// Text recognition, best engine first:
// 1. Android app: Google ML Kit Digital Ink, on the device, from the pen
//    strokes themselves (real handwriting, English and Arabic).
// 2. Browsers that have the Handwriting Recognition API (some Chrome builds).
// 3. Tesseract on a picture of the page. Good for printed text, weak on handwriting.

import { registerPlugin } from "@capacitor/core";
import type { Stroke } from "../ink/brushes";
import { splitLines } from "../ink/stylus";
import { isNative } from "../native";

export type HwLang = "en" | "ar";
const LANG_KEY = "bobbywriter-hwlang";
export function hwLang(): HwLang {
  const v = localStorage.getItem(LANG_KEY);
  if (v === "en" || v === "ar") return v;
  return navigator.language.startsWith("ar") ? "ar" : "en";
}
export const setHwLang = (l: HwLang) => localStorage.setItem(LANG_KEY, l);

export interface OcrResult { text: string; engine: "mlkit" | "browser" | "tesseract"; note?: string }

interface InkRecognizerPlugin {
  status(o: { lang: string }): Promise<{ downloaded: boolean }>;
  download(o: { lang: string }): Promise<void>;
  recognize(o: { lang: string; lines: number[][][] }): Promise<{ lines: string[] }>;
}
const InkRecognizer = registerPlugin<InkRecognizerPlugin>("InkRecognizer");

/** Strokes as [line][stroke][x, y, t, ...] with made-up but ordered timing. */
export function strokesForRecognizer(strokes: Stroke[]): number[][][] {
  let t = 0;
  return splitLines(strokes).map((line) => line.map((s) => {
    const out: number[] = [];
    for (let i = 0; i + 1 < s.pts.length; i += 3) { out.push(Math.round(s.pts[i] * 10) / 10, Math.round(s.pts[i + 1] * 10) / 10, t); t += 8; }
    t += 150;
    return out;
  }));
}

const mlTag = (lang: HwLang) => (lang === "ar" ? "ar" : "en-US");

/** Is the on-device handwriting model for this language ready? False off Android or on any error. */
export async function modelReady(lang: HwLang = hwLang()): Promise<boolean> {
  if (!isNative()) return false;
  try { return (await InkRecognizer.status({ lang: mlTag(lang) })).downloaded; } catch { return false; }
}
export async function downloadModel(lang: HwLang = hwLang()): Promise<void> {
  await InkRecognizer.download({ lang: mlTag(lang) });
}
/** Read groups of strokes (one per sheet) with ML Kit. The model must be downloaded. */
export async function readGroups(groups: Stroke[][], lang: HwLang = hwLang()): Promise<string> {
  const out: string[] = [];
  for (const g of groups) {
    const r = await InkRecognizer.recognize({ lang: mlTag(lang), lines: strokesForRecognizer(g) });
    const t = r.lines.map((l) => l.trim()).filter(Boolean).join("\n");
    if (t) out.push(t);
  }
  return out.join("\n\n");
}

async function mlkit(strokes: Stroke[], lang: HwLang, onProgress: (m: string) => void): Promise<string> {
  const tag = lang === "ar" ? "ar" : "en-US";
  const { downloaded } = await InkRecognizer.status({ lang: tag });
  if (!downloaded) {
    onProgress(`Downloading the ${lang === "ar" ? "Arabic" : "English"} handwriting model (one time, about 20 MB)…`);
    await InkRecognizer.download({ lang: tag });
  }
  onProgress("Reading handwriting…");
  const r = await InkRecognizer.recognize({ lang: tag, lines: strokesForRecognizer(strokes) });
  return r.lines.map((l) => l.trim()).filter(Boolean).join("\n");
}

interface HWStroke { addPoint(p: { x: number; y: number; t: number }): void }
interface HWDrawing { addStroke(s: HWStroke): void; getPrediction(): Promise<{ text: string }[]> }
interface HWRecognizer { startDrawing(o?: object): HWDrawing; finish(): void }
type HWNavigator = Navigator & { createHandwritingRecognizer?: (c: { languages: string[] }) => Promise<HWRecognizer> };
declare const HandwritingStroke: { new (): HWStroke } | undefined;

async function handwriting(strokes: Stroke[], lang: string): Promise<string | null> {
  const nav = navigator as HWNavigator;
  if (!nav.createHandwritingRecognizer || typeof HandwritingStroke === "undefined" || !strokes.length) return null;
  try {
    const rec = await nav.createHandwritingRecognizer({ languages: [lang] });
    const drawing = rec.startDrawing({ recognitionType: "text" });
    // Order strokes top-to-bottom, left-to-right in reading order of their start.
    for (const s of strokes) {
      const hs = new HandwritingStroke();
      for (let i = 0; i < s.pts.length; i += 3) hs.addPoint({ x: s.pts[i], y: s.pts[i + 1], t: i * 4 });
      drawing.addStroke(hs);
    }
    const p = await drawing.getPrediction();
    rec.finish();
    return p[0]?.text?.trim() || null;
  } catch {
    return null;
  }
}

export async function recognize(
  canvas: HTMLCanvasElement,
  strokes: Stroke[],
  onProgress: (msg: string) => void,
  lang: HwLang = hwLang(),
): Promise<OcrResult> {
  let note: string | undefined;
  if (isNative() && strokes.length) {
    try {
      const text = await mlkit(strokes, lang, onProgress);
      if (text) return { text, engine: "mlkit" };
      note = "The handwriting reader found no words, so this is the picture reader's attempt.";
    } catch (e) {
      note = `Handwriting reader unavailable (${(e as Error).message}). This is the picture reader's attempt, which is weaker on handwriting.`;
    }
  }
  onProgress("Reading handwriting…");
  const hw = await handwriting(strokes, lang);
  if (hw) return { text: hw, engine: "browser" };
  onProgress("Loading the text reader (first time downloads about 10 MB)…");
  const { createWorker } = await import("tesseract.js");
  const worker = await createWorker(["eng", "ara"], 1, {
    logger: (m: { status: string; progress: number }) => onProgress(`${m.status} ${Math.round((m.progress || 0) * 100)}%`),
  });
  try {
    const { data } = await worker.recognize(canvas);
    return { text: data.text.trim(), engine: "tesseract", note: note ?? (strokes.length && !isNative() ? "Read from a picture of the page. For real handwriting recognition, use the Android app." : undefined) };
  } finally {
    await worker.terminate();
  }
}
