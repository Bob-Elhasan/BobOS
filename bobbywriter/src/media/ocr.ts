// Text recognition. Handwriting goes to the browser's handwriting recognizer
// when the device has one (Chrome on some Android and ChromeOS builds);
// everything else, and the fallback, is Tesseract (English and Arabic).

import type { Stroke } from "../ink/brushes";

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
): Promise<string> {
  const lang = navigator.language.startsWith("ar") ? "ar" : "en";
  onProgress("Reading handwriting…");
  const hw = await handwriting(strokes, lang);
  if (hw) return hw;
  onProgress("Loading the text reader (first time downloads about 10 MB)…");
  const { createWorker } = await import("tesseract.js");
  const worker = await createWorker(["eng", "ara"], 1, {
    logger: (m: { status: string; progress: number }) => onProgress(`${m.status} ${Math.round((m.progress || 0) * 100)}%`),
  });
  try {
    const { data } = await worker.recognize(canvas);
    return data.text.trim();
  } finally {
    await worker.terminate();
  }
}
